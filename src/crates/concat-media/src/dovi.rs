//! Dolby Vision on phones.
//!
//! A phone that records "Dolby Vision" writes HEVC with a Dolby Vision
//! configuration record and, in every access unit, an RPU: metadata saying
//! how to turn the picture into light. Most of these files (profile 8.4 on an
//! iPhone, 8.1 elsewhere) carry an ordinary HLG or HDR10 picture underneath,
//! which the rest of the engine already reads. Profile 5 does not: its
//! picture is IPTPQc2, Dolby's own colour space, with no fallback, and read as
//! the YCbCr its container half-claims it comes out magenta and blue - the
//! skin pink, the shadows electric. This module recognises those streams and
//! rebuilds each picture as the HDR10 it stands for, from the RPU FFmpeg's
//! HEVC decoder hands over with every frame: the reshaping curves, then the
//! IPT to LMS matrix, PQ to light, LMS to BT.2020 RGB, and back to PQ, as
//! libplacebo does it for mpv (`pl_shader_dovi_reshape` and the
//! `PL_COLOR_SYSTEM_DOLBYVISION` decode). From there the frame is BT.2020 PQ
//! like any HDR10 clip, and is tone-mapped or kept HDR the same way.
//!
//! The arithmetic lives in [`Reshaper`], which knows nothing of FFmpeg; the
//! glue below reads FFmpeg's structures into it and writes the frame back.

use std::sync::OnceLock;

use ffmpeg_the_third as ffmpeg;

/// What a stream's Dolby Vision configuration record says.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct DoviConfig {
    /// The Dolby Vision profile: 5, 8, 7, 10...
    pub profile: u8,
    /// What the base layer is without the RPU: 0 nothing standard
    /// (IPTPQc2), 1 HDR10, 2 SDR, 4 HLG, 6 Blu-ray HDR10.
    pub compatibility: u8,
}

impl DoviConfig {
    /// Whether the picture must be rebuilt from the RPU to be seen at all:
    /// a base layer that is no standard colour space.
    pub fn needs_reshaping(&self) -> bool {
        self.compatibility == 0 && self.profile != 0
    }

    /// The HDR signal the picture is in once read - rebuilt, for one that
    /// needs it, or the base layer's own - when the container's colour
    /// tags say nothing: `Some(true)` for PQ, `Some(false)` for HLG, `None`
    /// for SDR or not known.
    pub fn pq(&self) -> Option<bool> {
        match self.compatibility {
            0 | 1 | 6 => Some(true),
            4 => Some(false),
            _ => None,
        }
    }
}

/// The SMPTE ST 2084 constants.
const PQ_M1: f32 = 2610.0 / 4096.0 / 4.0;
const PQ_M2: f32 = 2523.0 / 4096.0 * 128.0;
const PQ_C1: f32 = 3424.0 / 4096.0;
const PQ_C2: f32 = 2413.0 / 4096.0 * 32.0;
const PQ_C3: f32 = 2392.0 / 4096.0 * 32.0;

/// PQ signal to light, 1.0 being 10 000 cd/m2.
fn pq_eotf(x: f32) -> f32 {
    let p = x.clamp(0.0, 1.0).powf(1.0 / PQ_M2);
    ((p - PQ_C1).max(0.0) / (PQ_C2 - PQ_C3 * p)).powf(1.0 / PQ_M1)
}

/// Light to PQ signal.
fn pq_oetf(y: f32) -> f32 {
    let t = y.max(0.0).powf(PQ_M1);
    ((PQ_C1 + PQ_C2 * t) / (1.0 + PQ_C3 * t)).powf(PQ_M2)
}

/// Both PQ curves as tables, read with straight-line steps between entries:
/// the frame has millions of samples and the curves are costly. The light
/// table is indexed by the fourth root of the light, which spreads its
/// entries where the curve bends.
struct PqTables {
    eotf: Vec<f32>,
    oetf: Vec<f32>,
}

const PQ_STEPS: usize = 4096;

fn tables() -> &'static PqTables {
    static TABLES: OnceLock<PqTables> = OnceLock::new();
    TABLES.get_or_init(|| PqTables {
        eotf: (0..=PQ_STEPS).map(|i| pq_eotf(i as f32 / PQ_STEPS as f32)).collect(),
        oetf: (0..=PQ_STEPS)
            .map(|i| pq_oetf((i as f32 / PQ_STEPS as f32).powi(4)))
            .collect(),
    })
}

fn lookup(table: &[f32], x: f32) -> f32 {
    let at = x.clamp(0.0, 1.0) * PQ_STEPS as f32;
    let i = (at as usize).min(PQ_STEPS - 1);
    let f = at - i as f32;
    table[i] + (table[i + 1] - table[i]) * f
}

fn fast_eotf(x: f32) -> f32 {
    lookup(&tables().eotf, x)
}

fn fast_oetf(y: f32) -> f32 {
    lookup(&tables().oetf, y.clamp(0.0, 1.0).sqrt().sqrt())
}

/// One piece of a component's reshaping curve.
#[derive(Clone, Debug, PartialEq)]
pub enum Piece {
    /// `c0 + c1 s + c2 s^2` of the component itself.
    Poly([f32; 3]),
    /// Multivariate multiple regression over all three components, of
    /// order 1 to 3: a constant, then per order seven weights for
    /// `x, y, z, xy, xz, yz, xyz` raised to that order.
    Mmr {
        /// The constant term.
        constant: f32,
        /// The weights per order, as many as the order.
        weights: Vec<[f32; 7]>,
    },
}

/// One component's reshaping: pivots (as fractions of the code range) and
/// the piece between each two.
#[derive(Clone, Debug, PartialEq, Default)]
pub struct Curve {
    /// Ascending, two to nine of them; none means the identity.
    pub pivots: Vec<f32>,
    /// One fewer than the pivots.
    pub pieces: Vec<Piece>,
}

impl Curve {
    fn range(&self) -> (f32, f32) {
        match (self.pivots.first(), self.pivots.last()) {
            (Some(&lo), Some(&hi)) if self.pivots.len() >= 2 => (lo, hi),
            _ => (0.0, 1.0),
        }
    }

    /// The piece for `s`: the number of inner pivots at or below it.
    fn piece(&self, s: f32) -> Option<&Piece> {
        if self.pieces.is_empty() {
            return None;
        }
        let inner = &self.pivots[1..self.pivots.len() - 1];
        let index = inner.iter().take_while(|&&p| s >= p).count();
        self.pieces.get(index.min(self.pieces.len() - 1))
    }

    /// Reshapes component `own` of the clamped signal `sig`.
    fn apply(&self, sig: [f32; 3], own: usize) -> f32 {
        let s = sig[own];
        let out = match self.piece(s) {
            None => s,
            Some(Piece::Poly(c)) => (c[2] * s + c[1]) * s + c[0],
            Some(Piece::Mmr { constant, weights }) => {
                let [x, y, z] = sig;
                let first = [x, y, z, x * y, x * z, y * z, x * y * z];
                let mut terms = first;
                let mut sum = *constant;
                for (order, w) in weights.iter().enumerate() {
                    if order > 0 {
                        for (term, base) in terms.iter_mut().zip(first) {
                            *term *= base;
                        }
                    }
                    sum += w.iter().zip(terms).map(|(w, t)| w * t).sum::<f32>();
                }
                sum
            }
        };
        out.clamp(0.0, 1.0)
    }

    fn is_poly(&self) -> bool {
        self.pieces.iter().all(|piece| matches!(piece, Piece::Poly(_)))
    }
}

/// One frame's RPU, ready to apply.
#[derive(Clone, Debug, PartialEq)]
pub struct Reshaper {
    /// The base layer's bits a sample: codes are divided by `2^bits`.
    pub bits: u32,
    /// The reshaping of I, P and T.
    pub curves: [Curve; 3],
    /// The reshaped signal to L'M'S', after taking off [`Self::offset`].
    pub nonlinear: [[f32; 3]; 3],
    /// The neutral value of each reshaped component.
    pub offset: [f32; 3],
    /// Light LMS to the RPU's LMS, fed into Dolby's fixed LMS to BT.2020.
    pub linear: [[f32; 3]; 3],
}

/// BT.2020 RGB from Hunt-Pointer-Estevez LMS, without crosstalk: what the
/// RPU's LMS matrix feeds (libplacebo's `dovi_lms2rgb`).
const LMS_TO_RGB: [[f32; 3]; 3] = [
    [3.064_396_8, -2.165_961_2, 0.101_557_41],
    [-0.656_131_3, 1.785_569_4, -0.129_439_51],
    [0.017_360_634, -0.047_244_53, 1.029_889_5],
];

fn mul3(a: &[[f32; 3]; 3], b: &[[f32; 3]; 3]) -> [[f32; 3]; 3] {
    let mut m = [[0.0; 3]; 3];
    for (i, row) in m.iter_mut().enumerate() {
        for (j, cell) in row.iter_mut().enumerate() {
            *cell = (0..3).map(|k| a[i][k] * b[k][j]).sum();
        }
    }
    m
}

fn apply3(m: &[[f32; 3]; 3], v: [f32; 3]) -> [f32; 3] {
    [
        m[0][0] * v[0] + m[0][1] * v[1] + m[0][2] * v[2],
        m[1][0] * v[0] + m[1][1] * v[1] + m[1][2] * v[2],
        m[2][0] * v[0] + m[2][1] * v[1] + m[2][2] * v[2],
    ]
}

/// A 10-bit 4:2:0 picture's three planes, rows `stride` samples apart.
pub struct Planes<'a> {
    /// Width and height of the luma plane.
    pub width: usize,
    /// Height of the luma plane.
    pub height: usize,
    /// The luma (I) plane.
    pub y: &'a mut [u16],
    /// Samples between luma rows.
    pub y_stride: usize,
    /// The first chroma (P) plane.
    pub u: &'a mut [u16],
    /// The second chroma (T) plane.
    pub v: &'a mut [u16],
    /// Samples between chroma rows.
    pub c_stride: usize,
}

impl Reshaper {
    /// One signal value: IPT codes as fractions, reshaped, to PQ BT.2020 RGB.
    fn to_rgb(&self, ipt: [f32; 3], to_rgb: &[[f32; 3]; 3]) -> [f32; 3] {
        let shifted = [ipt[0] - self.offset[0], ipt[1] - self.offset[1], ipt[2] - self.offset[2]];
        let lms_pq = apply3(&self.nonlinear, shifted);
        let lms = [fast_eotf(lms_pq[0]), fast_eotf(lms_pq[1]), fast_eotf(lms_pq[2])];
        let rgb = apply3(to_rgb, lms);
        [fast_oetf(rgb[0]), fast_oetf(rgb[1]), fast_oetf(rgb[2])]
    }

    /// Rewrites `planes`, IPTPQc2 as decoded, as BT.2020 PQ YCbCr in video
    /// range, ten bits: the HDR10 picture the RPU describes. Each four
    /// luma samples share their chroma, which is the mean of their four.
    pub fn apply(&self, planes: Planes<'_>) {
        let Planes { width, height, y, y_stride, u, v, c_stride } = planes;
        if width == 0 || height == 0 {
            return;
        }
        let scale = 1.0 / (1u32 << self.bits.clamp(8, 16)) as f32;
        let max_code = ((1u32 << self.bits.clamp(8, 16)) - 1) as u16;
        let ranges = [self.curves[0].range(), self.curves[1].range(), self.curves[2].range()];
        let clamp_sig = |s: [f32; 3]| {
            [
                s[0].clamp(ranges[0].0, ranges[0].1),
                s[1].clamp(ranges[1].0, ranges[1].1),
                s[2].clamp(ranges[2].0, ranges[2].1),
            ]
        };
        let to_rgb = mul3(&LMS_TO_RGB, &self.linear);
        // Luma reshaped by its own value alone, as phones write it, is one
        // table for the whole frame.
        let luma_table: Option<Vec<f32>> = self.curves[0].is_poly().then(|| {
            (0..=max_code as u32)
                .map(|code| {
                    let s = (code as f32 * scale).clamp(ranges[0].0, ranges[0].1);
                    self.curves[0].apply([s, 0.0, 0.0], 0)
                })
                .collect()
        });

        let chroma_w = width.div_ceil(2);
        let chroma_h = height.div_ceil(2);
        // Rows of chroma in bands, one band to a thread.
        let threads = std::thread::available_parallelism().map_or(4, |n| n.get()).clamp(1, 8);
        let band = chroma_h.div_ceil(threads).max(1);
        let y_bands = y.chunks_mut(y_stride * band * 2);
        let u_bands = u.chunks_mut(c_stride * band);
        let v_bands = v.chunks_mut(c_stride * band);
        std::thread::scope(|scope| {
            for (index, ((yb, ub), vb)) in y_bands.zip(u_bands).zip(v_bands).enumerate() {
                let luma_table = luma_table.as_deref();
                let to_rgb = &to_rgb;
                let clamp_sig = &clamp_sig;
                scope.spawn(move || {
                    let first = index * band;
                    let rows = band.min(chroma_h.saturating_sub(first));
                    for cy in 0..rows {
                        for cx in 0..chroma_w {
                            // The block's luma samples, those inside the picture.
                            let mut at = [(0usize, false); 4];
                            let mut sum = 0.0;
                            let mut count = 0.0;
                            for (k, (dx, dy)) in [(0, 0), (1, 0), (0, 1), (1, 1)].into_iter().enumerate() {
                                let (lx, ly) = (cx * 2 + dx, (first + cy) * 2 + dy);
                                if lx < width && ly < height {
                                    let i = (cy * 2 + dy) * y_stride + lx;
                                    if i < yb.len() {
                                        at[k] = (i, true);
                                        sum += f32::from(yb[i].min(max_code)) * scale;
                                        count += 1.0;
                                    }
                                }
                            }
                            if count == 0.0 {
                                continue;
                            }
                            let ci = cy * c_stride + cx;
                            if ci >= ub.len() || ci >= vb.len() {
                                continue;
                            }
                            let p = f32::from(ub[ci].min(max_code)) * scale;
                            let t = f32::from(vb[ci].min(max_code)) * scale;
                            // Chroma reshaped against the block's mean luma.
                            let sig = clamp_sig([sum / count, p, t]);
                            let pr = self.curves[1].apply(sig, 1);
                            let tr = self.curves[2].apply(sig, 2);
                            let (mut cb, mut cr) = (0.0, 0.0);
                            for &(i, inside) in &at {
                                if !inside {
                                    continue;
                                }
                                let code = yb[i].min(max_code);
                                let ir = match luma_table {
                                    Some(table) => table[code as usize],
                                    None => {
                                        let s = clamp_sig([f32::from(code) * scale, p, t]);
                                        self.curves[0].apply(s, 0)
                                    }
                                };
                                let [r, g, b] = self.to_rgb([ir, pr, tr], to_rgb);
                                // BT.2020 non-constant luminance.
                                let luma = 0.2627 * r + 0.6780 * g + 0.0593 * b;
                                cb += (b - luma) / 1.8814;
                                cr += (r - luma) / 1.4746;
                                yb[i] = (64.0 + 876.0 * luma).round().clamp(64.0, 940.0) as u16;
                            }
                            ub[ci] = (512.0 + 896.0 * cb / count).round().clamp(64.0, 960.0) as u16;
                            vb[ci] = (512.0 + 896.0 * cr / count).round().clamp(64.0, 960.0) as u16;
                        }
                    }
                });
            }
        });
    }
}

// FFmpeg's Dolby Vision structures, as libavutil/dovi_meta.h in FFmpeg 8.1
// lays them out, and the frame glue. The bindings this crate builds against
// do not name them, so they are mirrored here field for field.

#[repr(C)]
#[allow(dead_code)]
struct RpuHeader {
    rpu_type: u8,
    rpu_format: u16,
    vdr_rpu_profile: u8,
    vdr_rpu_level: u8,
    chroma_resampling_explicit_filter_flag: u8,
    coef_data_type: u8,
    coef_log2_denom: u8,
    vdr_rpu_normalized_idc: u8,
    bl_video_full_range_flag: u8,
    bl_bit_depth: u8,
    el_bit_depth: u8,
    vdr_bit_depth: u8,
}

const MAX_PIECES: usize = 8;

#[repr(C)]
#[allow(dead_code)]
struct ReshapingCurve {
    num_pivots: u8,
    pivots: [u16; MAX_PIECES + 1],
    mapping_idc: [i32; MAX_PIECES],
    poly_order: [u8; MAX_PIECES],
    poly_coef: [[i64; 3]; MAX_PIECES],
    mmr_order: [u8; MAX_PIECES],
    mmr_constant: [i64; MAX_PIECES],
    mmr_coef: [[[i64; 7]; 3]; MAX_PIECES],
}

#[repr(C)]
#[allow(dead_code)]
struct DataMapping {
    vdr_rpu_id: u8,
    mapping_color_space: u8,
    mapping_chroma_format_idc: u8,
    curves: [ReshapingCurve; 3],
}

#[repr(C)]
#[derive(Clone, Copy)]
struct Ratio {
    num: i32,
    den: i32,
}

impl Ratio {
    fn get(self) -> f32 {
        if self.den == 0 { 0.0 } else { self.num as f32 / self.den as f32 }
    }
}

#[repr(C)]
#[allow(dead_code)]
struct ColorMetadata {
    dm_metadata_id: u8,
    scene_refresh_flag: u8,
    ycc_to_rgb_matrix: [Ratio; 9],
    ycc_to_rgb_offset: [Ratio; 3],
    rgb_to_lms_matrix: [Ratio; 9],
}

#[repr(C)]
#[allow(dead_code)]
struct Metadata {
    header_offset: usize,
    mapping_offset: usize,
    color_offset: usize,
}

/// The stream's Dolby Vision configuration record, when it has one.
pub(crate) fn config(stream: &ffmpeg::format::stream::Stream<'_>) -> Option<DoviConfig> {
    // SAFETY: the stream's codec parameters are valid for its lifetime, and
    // `coded_side_data` holds `nb_coded_side_data` entries; a configuration
    // record is nine bytes: version major and minor, profile, level, three
    // presence flags, the compatibility id and the compression.
    unsafe {
        let parameters = (*stream.as_ptr()).codecpar;
        let count = (*parameters).nb_coded_side_data;
        let entries = (*parameters).coded_side_data;
        for index in 0..count {
            let entry = entries.offset(index as isize);
            if (*entry).type_ == ffmpeg::sys::AVPacketSideDataType::DOVI_CONF && (*entry).size >= 9 {
                let bytes = std::slice::from_raw_parts((*entry).data, 9);
                return Some(DoviConfig {
                    profile: bytes[2],
                    compatibility: bytes[7],
                });
            }
        }
    }
    None
}

/// The RPU FFmpeg's decoder attached to `frame`, as a [`Reshaper`].
fn reshaper(frame: &ffmpeg::frame::Video) -> Option<Reshaper> {
    // SAFETY: the side data, when present, is an AVDOVIMetadata whose
    // offsets point at its header, mapping and colour structs inside the
    // same allocation, laid out as mirrored above.
    unsafe {
        let side = ffmpeg::sys::av_frame_get_side_data(
            frame.as_ptr(),
            ffmpeg::sys::AVFrameSideDataType::DOVI_METADATA,
        );
        if side.is_null() || (*side).data.is_null() {
            return None;
        }
        let base = (*side).data as *const u8;
        let meta = &*(base as *const Metadata);
        let header = &*(base.add(meta.header_offset) as *const RpuHeader);
        let mapping = &*(base.add(meta.mapping_offset) as *const DataMapping);
        let color = &*(base.add(meta.color_offset) as *const ColorMetadata);

        let bits = u32::from(header.bl_bit_depth).clamp(8, 16);
        let pivot_scale = 1.0 / (1u32 << bits) as f32;
        let coef_scale = 1.0 / (1u64 << header.coef_log2_denom.min(40)) as f32;
        let curve = |c: &ReshapingCurve| {
            let n = usize::from(c.num_pivots).min(MAX_PIECES + 1);
            if n < 2 {
                return Curve::default();
            }
            let pivots = c.pivots[..n].iter().map(|&p| f32::from(p) * pivot_scale).collect();
            let pieces = (0..n - 1)
                .map(|i| match c.mapping_idc[i] {
                    1 => Piece::Mmr {
                        constant: c.mmr_constant[i] as f32 * coef_scale,
                        weights: (0..usize::from(c.mmr_order[i]).clamp(1, 3))
                            .map(|j| c.mmr_coef[i][j].map(|w| w as f32 * coef_scale))
                            .collect(),
                    },
                    _ => {
                        let order = usize::from(c.poly_order[i]);
                        let mut k = [0.0f32; 3];
                        for (j, slot) in k.iter_mut().enumerate() {
                            if j <= order {
                                *slot = c.poly_coef[i][j] as f32 * coef_scale;
                            }
                        }
                        Piece::Poly(k)
                    }
                })
                .collect();
            Curve { pivots, pieces }
        };
        let matrix = |m: &[Ratio; 9]| {
            [
                [m[0].get(), m[1].get(), m[2].get()],
                [m[3].get(), m[4].get(), m[5].get()],
                [m[6].get(), m[7].get(), m[8].get()],
            ]
        };
        Some(Reshaper {
            bits,
            curves: [curve(&mapping.curves[0]), curve(&mapping.curves[1]), curve(&mapping.curves[2])],
            nonlinear: matrix(&color.ycc_to_rgb_matrix),
            offset: color.ycc_to_rgb_offset.map(Ratio::get),
            linear: matrix(&color.rgb_to_lms_matrix),
        })
    }
}

/// Rebuilds a profile 5 picture as HDR10 in place and tags it so: BT.2020,
/// PQ, video range. Gives back whether it did - not for a frame without an
/// RPU or in a format other than ten-bit 4:2:0, which pass as they are.
pub(crate) fn rebuild(frame: &mut ffmpeg::frame::Video) -> bool {
    use ffmpeg::format::Pixel;
    if frame.format() != Pixel::YUV420P10LE {
        return false;
    }
    let Some(reshaper) = reshaper(frame) else {
        return false;
    };
    // The codec keeps decoded pictures as references for the ones after,
    // sharing their memory with the frame it hands out: written in place,
    // every later picture would be predicted from the rebuilt one. A frame
    // that is not the reader's alone is copied first.
    // SAFETY: a valid frame this reader owns.
    if unsafe { ffmpeg::sys::av_frame_make_writable(frame.as_mut_ptr()) } < 0 {
        return false;
    }
    let width = frame.width() as usize;
    let height = frame.height() as usize;
    let y_stride = frame.stride(0) / 2;
    let c_stride = frame.stride(1) / 2;
    if frame.stride(2) / 2 != c_stride {
        return false;
    }
    // SAFETY: a decoded YUV420P10LE frame's three planes, each `stride`
    // bytes a row and as many rows as its plane has, two bytes a sample;
    // the planes are separate allocations or separate ranges of one.
    unsafe {
        let raw = frame.as_mut_ptr();
        let chroma_h = height.div_ceil(2);
        let y = std::slice::from_raw_parts_mut((*raw).data[0] as *mut u16, y_stride * height);
        let u = std::slice::from_raw_parts_mut((*raw).data[1] as *mut u16, c_stride * chroma_h);
        let v = std::slice::from_raw_parts_mut((*raw).data[2] as *mut u16, c_stride * chroma_h);
        reshaper.apply(Planes { width, height, y, y_stride, u, v, c_stride });
    }
    frame.set_color_primaries(ffmpeg::color::Primaries::BT2020);
    frame.set_color_transfer_characteristic(ffmpeg::color::TransferCharacteristic::SMPTE2084);
    frame.set_color_space(ffmpeg::color::Space::BT2020NCL);
    frame.set_color_range(ffmpeg::color::Range::MPEG);
    true
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_pq_tables_follow_the_curves() {
        for i in 0..=100 {
            let x = i as f32 / 100.0;
            assert!((fast_eotf(x) - pq_eotf(x)).abs() < 2e-3 * pq_eotf(x).max(1e-4), "{x}");
            assert!((fast_oetf(pq_eotf(x)) - x).abs() < 2e-3, "{x}");
        }
    }

    #[test]
    fn grey_stays_grey() {
        // FFmpeg's default colour metadata: a neutral signal is neutral light.
        let reshaper = Reshaper {
            bits: 10,
            curves: Default::default(),
            nonlinear: [[1.1688, 0.0, 1.7996], [1.1688, -0.2141, -0.5350], [1.1688, 2.1206, 0.0]],
            offset: [1.0 / 16.0, 0.5, 0.5],
            linear: [
                [5845.0 / 16384.0, 9702.0 / 16384.0, 837.0 / 16384.0],
                [2568.0 / 16384.0, 12256.0 / 16384.0, 1561.0 / 16384.0],
                [0.0, 679.0 / 16384.0, 15705.0 / 16384.0],
            ],
        };
        let to_rgb = mul3(&LMS_TO_RGB, &reshaper.linear);
        let [r, g, b] = reshaper.to_rgb([0.5, 0.5, 0.5], &to_rgb);
        assert!((r - g).abs() < 3e-3 && (g - b).abs() < 3e-3, "{r} {g} {b}");
    }

    #[test]
    fn a_polynomial_and_an_mmr_piece_reshape_as_written() {
        let curve = Curve {
            pivots: vec![0.0, 0.5, 1.0],
            pieces: vec![
                Piece::Poly([0.1, 1.0, 0.0]),
                Piece::Mmr { constant: 0.2, weights: vec![[0.5, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0]] },
            ],
        };
        assert!((curve.apply([0.25, 0.0, 0.0], 0) - 0.35).abs() < 1e-6);
        assert!((curve.apply([0.8, 0.0, 0.0], 0) - 0.6).abs() < 1e-6);
    }
}
