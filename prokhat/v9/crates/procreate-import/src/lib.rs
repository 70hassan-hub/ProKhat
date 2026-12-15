pub mod archive;
pub mod blend;
pub mod chunk;
pub mod error;

use std::io::{Read, Seek};

use zip::ZipArchive;

pub use archive::{ColorSpace, LayerNode, ProcreateDocument, SilicaLayer};
pub use blend::ProKhatBlendMode;
pub use chunk::{premultiply_rgba8_in_place, unpremultiply_rgba8_in_place, AlphaMode, ChunkCoord, DecodedTile};
pub use error::{ImportError, ImportWarning};

pub struct ProcreateArchive<R: Read + Seek> {
    zip: ZipArchive<R>,
}

impl<R: Read + Seek> ProcreateArchive<R> {
    pub fn open(reader: R) -> Result<Self, ImportError> {
        Ok(Self { zip: ZipArchive::new(reader)? })
    }

    /// Fast path for gallery cards and Android import preview sheets.
    pub fn thumbnail_png(&mut self) -> Result<Option<Vec<u8>>, ImportError> {
        match self.zip.by_name("QuickLook/Thumbnail.png") {
            Ok(mut entry) => {
                let mut buf = Vec::with_capacity(entry.size() as usize);
                entry.read_to_end(&mut buf)?;
                Ok(Some(buf))
            }
            Err(zip::result::ZipError::FileNotFound) => Ok(None),
            Err(e) => Err(ImportError::Zip(e)),
        }
    }

    pub fn parse_document(&mut self) -> Result<ProcreateDocument, ImportError> {
        let mut entry = self
            .zip
            .by_name("Document.archive")
            .map_err(|_| ImportError::MissingEntry("Document.archive"))?;
        let mut bytes = Vec::with_capacity(entry.size() as usize);
        entry.read_to_end(&mut bytes)?;
        archive::parse_document_archive(&bytes)
    }

    /// Streams one tile at a time for a given layer UUID directly into ProKhat's
    /// compressed off-GPU tile store, keeping RAM flat on 100+ layer files.
    pub fn stream_layer_tiles<F>(
        &mut self,
        doc: &ProcreateDocument,
        layer_uuid: &str,
        layer_name: &str,
        on_tile: F,
    ) -> Result<Vec<ImportWarning>, ImportError>
    where
        F: FnMut(DecodedTile) -> Result<(), ImportError>,
    {
        self.stream_layer_tiles_with_alpha(
            doc,
            layer_uuid,
            layer_name,
            AlphaMode::Premultiplied,
            on_tile,
        )
    }

    pub fn stream_layer_tiles_with_alpha<F>(
        &mut self,
        doc: &ProcreateDocument,
        layer_uuid: &str,
        layer_name: &str,
        target_alpha: AlphaMode,
        mut on_tile: F,
    ) -> Result<Vec<ImportWarning>, ImportError>
    where
        F: FnMut(DecodedTile) -> Result<(), ImportError>,
    {
        let prefix = format!("{layer_uuid}/");
        let entries: Vec<(String, ChunkCoord, bool)> = self
            .zip
            .file_names()
            .filter_map(|path| {
                let file = path.strip_prefix(&prefix)?;
                let (coord, is_lz4) = chunk::parse_chunk_filename(file)?;
                Some((path.to_owned(), coord, is_lz4))
            })
            .collect();

        let mut warnings = Vec::new();
        let mut raw_buf = Vec::new();

        for (path, coord, is_lz4) in entries {
            let Some((tile_w, tile_h)) =
                chunk::tile_dimensions(coord, doc.width, doc.height, doc.tile_size)
            else {
                continue;
            };

            raw_buf.clear();
            {
                let mut entry = self.zip.by_name(&path)?;
                entry.read_to_end(&mut raw_buf)?;
            }

            match chunk::decode_chunk_with_alpha(&raw_buf, tile_w, tile_h, is_lz4, target_alpha) {
                Ok(rgba8) => on_tile(DecodedTile {
                    coord,
                    width: tile_w,
                    height: tile_h,
                    rgba8,
                })?,
                Err(e) => warnings.push(ImportWarning::CorruptChunkSkipped {
                    layer: layer_name.to_owned(),
                    col: coord.col,
                    row: coord.row,
                    reason: e.to_string(),
                }),
            }
        }

        Ok(warnings)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_matepad_3_2_cgsize_and_edge_tiles() {
        let (w, h) = archive::parse_cgsize("{2880, 1920}").unwrap();
        assert_eq!((w, h), (2880, 1920));
        let edge = chunk::tile_dimensions(ChunkCoord { col: 11, row: 7 }, w, h, 256);
        assert_eq!(edge, Some((64, 128)));
    }

    #[test]
    fn roundtrips_lz4_chunk_with_vertical_flip() {
        let mut stored = vec![
            0, 0, 255, 255, 0, 0, 255, 255,
            255, 0, 0, 255, 255, 0, 0, 255,
        ];
        let compressed = lz4_flex::block::compress(&stored);
        let decoded = chunk::decode_chunk_to_rgba8(&compressed, 2, 2, true).unwrap();
        chunk::flip_rows_in_place(&mut stored, 2, 2);
        assert_eq!(decoded, stored);
        assert_eq!(&decoded[0..4], &[255, 0, 0, 255]);
    }

    #[test]
    fn maps_silica_blend_modes() {
        assert_eq!(blend::from_silica_id(1), Some(ProKhatBlendMode::Multiply));
        assert_eq!(blend::from_silica_id(26), Some(ProKhatBlendMode::Divide));
        assert_eq!(blend::from_silica_id(999), None);
    }

    #[test]
    fn roundtrips_straight_and_premultiplied_alpha_without_halos() {
        // Semi-transparent brushed copper pixel (50% alpha)
        let mut px = vec![0xDF, 0x88, 0x56, 128, 0, 0, 0, 0];
        premultiply_rgba8_in_place(&mut px);
        assert!(px[0] < 0xDF && px[0] > 0x60);
        unpremultiply_rgba8_in_place(&mut px);
        assert!((px[0] as i32 - 0xDF).abs() <= 2);
        assert!((px[1] as i32 - 0x88).abs() <= 2);
        assert!((px[2] as i32 - 0x56).abs() <= 2);
        assert_eq!(&px[4..8], &[0, 0, 0, 0]);
    }
}
