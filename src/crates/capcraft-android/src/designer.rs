// SPDX-License-Identifier: AGPL-3.0-or-later
// SPDX-FileCopyrightText: 2026 Capluka contributors

//! The photo designer's cutout: the person in one picture, found on the
//! phone by the compiled-in selfie model. Nothing is downloaded and nothing
//! leaves the phone; the Kotlin side turns the mask into the layer's own.

use std::sync::OnceLock;

use concat_core::frame::Frame;
use concat_vision::Segmenter;

use crate::MobileError;

/// A mask covering the whole picture it was found in, one byte a pixel
/// (0 background … 255 person), `width` × `height`.
#[derive(Debug, Clone, uniffi::Record)]
pub struct DesignerMask {
    /// Columns.
    pub width: u32,
    /// Rows.
    pub height: u32,
    /// `width` × `height` bytes, row by row from the top.
    pub data: Vec<u8>,
}

/// The selfie model, loaded the first time it is asked for.
fn selfie() -> Result<&'static Segmenter, MobileError> {
    static ONE: OnceLock<Result<Segmenter, String>> = OnceLock::new();
    ONE.get_or_init(|| {
        concat_vision::runtime::ready()?;
        Segmenter::selfie()
    })
    .as_ref()
    .map_err(|error| MobileError::Failed(error.clone()))
}

/// The person mask of a picture: `rgba` is `width` × `height` pixels of
/// RGBA bytes. Blocking: call it off the main thread.
#[uniffi::export]
pub fn designer_person_mask(rgba: Vec<u8>, width: u32, height: u32) -> Result<DesignerMask, MobileError> {
    let frame = Frame::from_rgba(width, height, rgba)
        .ok_or_else(|| MobileError::Failed("designer: the picture's size and bytes disagree".to_owned()))?;
    let segmenter = selfie()?;
    segmenter.begin();
    let mask = segmenter.mask(&frame).map_err(MobileError::Failed)?;
    Ok(DesignerMask {
        width: mask.width(),
        height: mask.height(),
        data: mask.bytes().to_vec(),
    })
}
