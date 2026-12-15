use std::io::Cursor;

use image::{Rgba, RgbaImage};
use procreate_export::{write_procreate_archive, ExportDocumentMeta, ExportNode, ExportRasterLayer};
use procreate_import::{ColorSpace, LayerNode, ProKhatBlendMode, ProcreateArchive};

#[test]
fn export_then_reimport_roundtrip_preserves_metadata_and_pixels() {
    let (w, h) = (300u32, 260u32);
    let mut layer_rgba = vec![0u8; (w * h * 4) as usize];
    let corner_idx = ((259 * w + 299) * 4) as usize;
    layer_rgba[corner_idx..corner_idx + 4].copy_from_slice(&[0xDF, 0x88, 0x56, 0xFF]);

    let meta = ExportDocumentMeta {
        name: "MatePad Roundtrip".into(),
        width: w,
        height: h,
        tile_size: 256,
        dpi: 300.0,
        color_profile: ColorSpace::DisplayP3,
        background_color: [0.098, 0.114, 0.208, 1.0],
        background_hidden: false,
    };

    let nodes = vec![ExportNode::Group {
        name: "Ink & Color".into(),
        hidden: false,
        children: vec![ExportNode::Raster(ExportRasterLayer {
            name: "Copper Corner".into(),
            opacity: 0.85,
            hidden: false,
            blend_mode: ProKhatBlendMode::Multiply,
            alpha_locked: true,
            clipped: false,
            is_reference: false,
            rgba8: layer_rgba,
            mask_rgba8: None,
        })],
    }];

    let preview = RgbaImage::from_pixel(w, h, Rgba([0x19, 0x1D, 0x35, 0xFF]));
    let mut zip_bytes = Cursor::new(Vec::new());
    write_procreate_archive(&mut zip_bytes, &meta, &nodes, Some(&preview)).unwrap();

    zip_bytes.set_position(0);
    let mut archive = ProcreateArchive::open(zip_bytes).unwrap();
    assert!(archive.thumbnail_png().unwrap().is_some());

    let doc = archive.parse_document().unwrap();
    assert_eq!((doc.width, doc.height), (w, h));
    assert_eq!(doc.color_profile, ColorSpace::DisplayP3);
    assert_eq!(doc.layers.len(), 1);

    let LayerNode::Group { name, children, .. } = &doc.layers[0] else {
        panic!("expected top-level group");
    };
    assert_eq!(name, "Ink & Color");
    let LayerNode::Raster(reimported) = &children[0] else {
        panic!("expected raster layer inside group");
    };
    assert_eq!(reimported.blend_mode, ProKhatBlendMode::Multiply);
    assert!(reimported.alpha_locked);

    let mut decoded_tiles = Vec::new();
    archive
        .stream_layer_tiles(&doc, &reimported.uuid, &reimported.name, |tile| {
            decoded_tiles.push(tile);
            Ok(())
        })
        .unwrap();

    assert_eq!(decoded_tiles.len(), 1);
    let tile = &decoded_tiles[0];
    assert_eq!((tile.coord.col, tile.coord.row), (1, 1));
    assert_eq!((tile.width, tile.height), (44, 4));
    let px_idx = ((3 * 44 + 43) * 4) as usize;
    assert_eq!(&tile.rgba8[px_idx..px_idx + 4], &[0xDF, 0x88, 0x56, 0xFF]);
}


#[test]
fn streaming_export_handles_straight_alpha_without_full_layer_buffers() {
    use procreate_export::{
        write_procreate_archive_streaming, ExportError, ExportTileSource, StreamingExportNode,
        StreamingRasterLayer,
    };
    use procreate_import::AlphaMode;

    struct SingleTileSource(Vec<u8>);
    impl ExportTileSource for SingleTileSource {
        fn for_each_tile<F>(&mut self, _id: &str, is_mask: bool, mut emit: F) -> Result<(), ExportError>
        where
            F: FnMut(u32, u32, u32, u32, &[u8]) -> Result<(), ExportError>,
        {
            if !is_mask {
                emit(0, 0, 4, 4, &self.0)?;
            }
            Ok(())
        }
    }

    // 4x4 straight-alpha semi-transparent brushed copper tile
    let mut tile = vec![0u8; 4 * 4 * 4];
    for px in tile.chunks_exact_mut(4) {
        px.copy_from_slice(&[0xDF, 0x88, 0x56, 128]);
    }

    let meta = ExportDocumentMeta {
        name: "Streaming Test".into(),
        width: 4,
        height: 4,
        tile_size: 256,
        dpi: 300.0,
        color_profile: ColorSpace::DisplayP3,
        background_color: [0.098, 0.114, 0.208, 1.0],
        background_hidden: false,
    };
    let nodes = vec![StreamingExportNode::Raster(StreamingRasterLayer {
        source_id: "layer_0000".into(),
        name: "Copper Glaze".into(),
        opacity: 1.0,
        hidden: false,
        blend_mode: ProKhatBlendMode::Normal,
        alpha_locked: false,
        clipped: false,
        is_reference: false,
        has_mask: false,
    })];

    let mut out = Cursor::new(Vec::new());
    let mut src = SingleTileSource(tile);
    write_procreate_archive_streaming(&mut out, &meta, &nodes, AlphaMode::Straight, &mut src, None)
        .unwrap();

    out.set_position(0);
    let mut arch = ProcreateArchive::open(out).unwrap();
    let doc = arch.parse_document().unwrap();
    let LayerNode::Raster(r) = &doc.layers[0] else { panic!("expected raster") };

    let mut tiles = Vec::new();
    arch.stream_layer_tiles_with_alpha(&doc, &r.uuid, &r.name, AlphaMode::Straight, |t| {
        tiles.push(t);
        Ok(())
    })
    .unwrap();

    assert_eq!(tiles.len(), 1);
    assert!((tiles[0].rgba8[0] as i32 - 0xDF).abs() <= 2);
    assert_eq!(tiles[0].rgba8[3], 128);
}
