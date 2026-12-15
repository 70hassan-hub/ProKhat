use crate::error::ImportError;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ChunkCoord {
    pub col: u32,
    pub row: u32,
}

/// Controls whether decoded RGBA8 tiles retain Procreate's native premultiplied alpha
/// or are converted to straight (unpremultiplied) alpha for engines expecting straight RGBA8.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum AlphaMode {
    /// Native Procreate chunk format (RGB channels pre-multiplied by alpha).
    #[default]
    Premultiplied,
    /// Unpremultiplied (straight) RGB + Alpha; avoids dark halos on straight-alpha compositors.
    Straight,
}

#[derive(Debug, Clone)]
pub struct DecodedTile {
    pub coord: ChunkCoord,
    pub width: u32,
    pub height: u32,
    /// Top-to-bottom RGBA8 pixels (length = width * height * 4).
    pub rgba8: Vec<u8>,
}

/// Computes cropped edge-tile dimensions for canvases not divisible by `tile_size`.
pub fn tile_dimensions(
    coord: ChunkCoord,
    canvas_w: u32,
    canvas_h: u32,
    tile_size: u32,
) -> Option<(u32, u32)> {
    let x0 = coord.col.checked_mul(tile_size)?;
    let y0 = coord.row.checked_mul(tile_size)?;
    if x0 >= canvas_w || y0 >= canvas_h {
        return None;
    }
    Some((
        tile_size.min(canvas_w - x0),
        tile_size.min(canvas_h - y0),
    ))
}

/// Parses `<col>~<row>.chunk` or `<col>~<row>.lz4`.
pub fn parse_chunk_filename(filename: &str) -> Option<(ChunkCoord, bool)> {
    let (stem, is_lz4) = if let Some(s) = filename.strip_suffix(".lz4") {
        (s, true)
    } else if let Some(s) = filename.strip_suffix(".chunk") {
        (s, false)
    } else {
        return None;
    };

    let (col_s, row_s) = stem.split_once('~')?;
    let col = col_s.parse::<u32>().ok()?;
    let row = row_s.parse::<u32>().ok()?;
    Some((ChunkCoord { col, row }, is_lz4))
}

pub fn decode_chunk_to_rgba8(
    raw: &[u8],
    tile_w: u32,
    tile_h: u32,
    prefer_lz4: bool,
) -> Result<Vec<u8>, ImportError> {
    decode_chunk_with_alpha(raw, tile_w, tile_h, prefer_lz4, AlphaMode::Premultiplied)
}

pub fn decode_chunk_with_alpha(
    raw: &[u8],
    tile_w: u32,
    tile_h: u32,
    prefer_lz4: bool,
    target_alpha: AlphaMode,
) -> Result<Vec<u8>, ImportError> {
    let expected = (tile_w as usize)
        .checked_mul(tile_h as usize)
        .and_then(|px| px.checked_mul(4))
        .ok_or_else(|| ImportError::ChunkDecode {
            codec: "none",
            detail: "tile byte length overflow".into(),
        })?;

    let mut out = vec![0u8; expected];

    let decoded = if prefer_lz4 {
        try_lz4(raw, &mut out).or_else(|_| try_lzo(raw, &mut out))
    } else {
        try_lzo(raw, &mut out).or_else(|_| try_lz4(raw, &mut out))
    }?;

    if decoded != expected {
        return Err(ImportError::ChunkDecode {
            codec: if prefer_lz4 { "lz4" } else { "lzo1x" },
            detail: format!("expected {expected} bytes, got {decoded}"),
        });
    }

    flip_rows_in_place(&mut out, tile_w as usize, tile_h as usize);
    if target_alpha == AlphaMode::Straight {
        unpremultiply_rgba8_in_place(&mut out);
    }
    Ok(out)
}

/// Converts premultiplied RGBA8 pixels to straight alpha in-place without division by zero.
pub fn unpremultiply_rgba8_in_place(buf: &mut [u8]) {
    for px in buf.chunks_exact_mut(4) {
        let a = px[3] as u32;
        if a == 0 {
            px[0] = 0;
            px[1] = 0;
            px[2] = 0;
        } else if a < 255 {
            let half = a / 2;
            px[0] = (((px[0] as u32) * 255 + half) / a).min(255) as u8;
            px[1] = (((px[1] as u32) * 255 + half) / a).min(255) as u8;
            px[2] = (((px[2] as u32) * 255 + half) / a).min(255) as u8;
        }
    }
}

/// Converts straight RGBA8 pixels into Procreate-native premultiplied alpha in-place.
pub fn premultiply_rgba8_in_place(buf: &mut [u8]) {
    for px in buf.chunks_exact_mut(4) {
        let a = px[3] as u32;
        if a == 0 {
            px[0] = 0;
            px[1] = 0;
            px[2] = 0;
        } else if a < 255 {
            px[0] = (((px[0] as u32) * a + 127) / 255) as u8;
            px[1] = (((px[1] as u32) * a + 127) / 255) as u8;
            px[2] = (((px[2] as u32) * a + 127) / 255) as u8;
        }
    }
}

fn try_lz4(raw: &[u8], out: &mut [u8]) -> Result<usize, ImportError> {
    lz4_flex::block::decompress_into(raw, out).map_err(|e| ImportError::ChunkDecode {
        codec: "lz4",
        detail: e.to_string(),
    })
}

fn try_lzo(raw: &[u8], out: &mut [u8]) -> Result<usize, ImportError> {
    lzo::decompress_into(raw, out).map_err(|e| ImportError::ChunkDecode {
        codec: "lzo1x",
        detail: format!("{e:?}"),
    })
}

pub(crate) fn flip_rows_in_place(buf: &mut [u8], width: usize, height: usize) {
    let stride = width * 4;
    for y in 0..(height / 2) {
        let top = y * stride;
        let bottom = (height - 1 - y) * stride;
        for x in 0..stride {
            buf.swap(top + x, bottom + x);
        }
    }
}
