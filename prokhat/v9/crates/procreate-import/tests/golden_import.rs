use std::collections::BTreeMap;
use std::fs::File;
use std::io::{BufReader, Cursor, Read, Seek, Write};
use std::path::PathBuf;

use image::{imageops::FilterType, ImageFormat, Rgba, RgbaImage};
use plist::{Dictionary, Uid, Value};
use procreate_import::{LayerNode, ProKhatBlendMode, ProcreateArchive, ProcreateDocument};
use zip::write::SimpleFileOptions;
use zip::ZipWriter;

fn composite_document<R: Read + Seek>(
    archive: &mut ProcreateArchive<R>,
    doc: &ProcreateDocument,
) -> RgbaImage {
    let mut canvas = RgbaImage::new(doc.width, doc.height);

    let bg = if doc.background_hidden {
        [0u8, 0, 0, 0]
    } else {
        [
            to_u8(doc.background_color[0]),
            to_u8(doc.background_color[1]),
            to_u8(doc.background_color[2]),
            to_u8(doc.background_color[3]),
        ]
    };
    for px in canvas.pixels_mut() {
        *px = Rgba(bg);
    }

    let mut ordered_layers = Vec::new();
    collect_visible_layers(&doc.layers, &mut ordered_layers);
    ordered_layers.reverse();

    for layer in ordered_layers {
        let mut layer_img = RgbaImage::from_pixel(doc.width, doc.height, Rgba([0, 0, 0, 0]));
        let _ = archive.stream_layer_tiles(doc, &layer.uuid, &layer.name, |tile| {
            let ox = tile.coord.col * doc.tile_size;
            let oy = tile.coord.row * doc.tile_size;
            for y in 0..tile.height {
                for x in 0..tile.width {
                    let i = ((y * tile.width + x) * 4) as usize;
                    layer_img.put_pixel(
                        ox + x,
                        oy + y,
                        Rgba([
                            tile.rgba8[i],
                            tile.rgba8[i + 1],
                            tile.rgba8[i + 2],
                            tile.rgba8[i + 3],
                        ]),
                    );
                }
            }
            Ok(())
        });

        blend_onto(&mut canvas, &layer_img, layer.opacity, layer.blend_mode);
    }

    apply_canvas_transforms(canvas, doc)
}

fn collect_visible_layers<'a>(
    nodes: &'a [LayerNode],
    out: &mut Vec<&'a procreate_import::SilicaLayer>,
) {
    for node in nodes {
        match node {
            LayerNode::Group { hidden, children, .. } => {
                if !*hidden {
                    collect_visible_layers(children, out);
                }
            }
            LayerNode::Raster(layer) => {
                if !layer.hidden {
                    out.push(layer);
                }
            }
        }
    }
}

fn blend_onto(dst: &mut RgbaImage, src: &RgbaImage, opacity: f32, mode: ProKhatBlendMode) {
    for (d, s) in dst.pixels_mut().zip(src.pixels()) {
        let sa = (s[3] as f32 / 255.0) * opacity;
        if sa <= 0.0 {
            continue;
        }
        let da = d[3] as f32 / 255.0;
        let out_a = sa + da * (1.0 - sa);
        if out_a <= 0.0 {
            continue;
        }

        let mut out_rgb = [0u8; 3];
        for c in 0..3 {
            let sc = s[c] as f32 / 255.0;
            let dc = d[c] as f32 / 255.0;
            let blended = match mode {
                ProKhatBlendMode::Multiply => sc * dc,
                ProKhatBlendMode::Screen => 1.0 - (1.0 - sc) * (1.0 - dc),
                ProKhatBlendMode::LinearDodgeAdd => (sc + dc).min(1.0),
                ProKhatBlendMode::Darken => sc.min(dc),
                ProKhatBlendMode::Lighten => sc.max(dc),
                ProKhatBlendMode::Difference => (sc - dc).abs(),
                ProKhatBlendMode::Overlay => {
                    if dc < 0.5 { 2.0 * sc * dc } else { 1.0 - 2.0 * (1.0 - sc) * (1.0 - dc) }
                }
                _ => sc,
            };
            let comp = (sa * (1.0 - da) * sc + sa * da * blended + (1.0 - sa) * da * dc) / out_a;
            out_rgb[c] = to_u8(comp);
        }

        *d = Rgba([out_rgb[0], out_rgb[1], out_rgb[2], to_u8(out_a)]);
    }
}

fn apply_canvas_transforms(mut img: RgbaImage, doc: &ProcreateDocument) -> RgbaImage {
    img = match doc.orientation {
        2 => image::imageops::rotate180(&img),
        3 => image::imageops::rotate90(&img),
        4 => image::imageops::rotate270(&img),
        _ => img,
    };
    if doc.flipped_horizontally {
        img = image::imageops::flip_horizontal(&img);
    }
    if doc.flipped_vertically {
        img = image::imageops::flip_vertical(&img);
    }
    img
}

fn mean_abs_error(a: &RgbaImage, b: &RgbaImage) -> f64 {
    assert_eq!(a.dimensions(), b.dimensions());
    let mut sum = 0u64;
    let mut count = 0u64;
    for (pa, pb) in a.pixels().zip(b.pixels()) {
        for c in 0..3 {
            sum += (pa[c] as i32 - pb[c] as i32).unsigned_abs() as u64;
            count += 1;
        }
    }
    sum as f64 / count as f64
}

fn to_u8(v: f32) -> u8 {
    (v.clamp(0.0, 1.0) * 255.0).round() as u8
}

fn build_synthetic_procreate_bytes() -> Vec<u8> {
    let w = 64u32;
    let h = 64u32;

    let mut bottom_rgba = vec![0u8; (w * h * 4) as usize];
    for px in bottom_rgba.chunks_exact_mut(4) {
        px.copy_from_slice(&[0xDF, 0x88, 0x56, 0xFF]);
    }
    let mut top_rgba = vec![0u8; (w * h * 4) as usize];
    for y in (h / 2)..h {
        for x in 0..w {
            let i = ((y * w + x) * 4) as usize;
            top_rgba[i..i + 4].copy_from_slice(&[0x19, 0x1D, 0x35, 0xFF]);
        }
    }

    let mut expected = RgbaImage::from_pixel(w, h, Rgba([0xDF, 0x88, 0x56, 0xFF]));
    for y in 0..(h / 2) {
        for x in 0..w {
            let mut dst_px = expected.get_pixel(x, y).0;
            let src_px = [0x19u8, 0x1D, 0x35];
            for c in 0..3 {
                let dc = dst_px[c] as f32 / 255.0;
                let sc = src_px[c] as f32 / 255.0;
                let blended = 0.5 * (sc * dc) + 0.5 * dc;
                dst_px[c] = to_u8(blended);
            }
            expected.put_pixel(x, y, Rgba(dst_px));
        }
    }
    let mut thumb_png = Vec::new();
    expected
        .write_to(&mut Cursor::new(&mut thumb_png), ImageFormat::Png)
        .unwrap();

    let mut objects: Vec<Value> = vec![Value::String("$null".into())];

    let mut doc = Dictionary::new();
    doc.insert("name".into(), Value::Uid(Uid::new(2)));
    doc.insert("size".into(), Value::Uid(Uid::new(3)));
    doc.insert("tileSize".into(), Value::Integer(256u64.into()));
    doc.insert("orientation".into(), Value::Integer(1u64.into()));
    doc.insert("backgroundHidden".into(), Value::Boolean(false));
    doc.insert("layers".into(), Value::Uid(Uid::new(4)));
    objects.push(Value::Dictionary(doc));
    objects.push(Value::String("SyntheticGolden".into()));
    objects.push(Value::String("{64, 64}".into()));

    let mut layers_arr = Dictionary::new();
    layers_arr.insert(
        "NS.objects".into(),
        Value::Array(vec![Value::Uid(Uid::new(5)), Value::Uid(Uid::new(6))]),
    );
    objects.push(Value::Dictionary(layers_arr));

    let mut l_top = Dictionary::new();
    l_top.insert("UUID".into(), Value::String("LAYER-TOP".into()));
    l_top.insert("name".into(), Value::String("Multiply Shade".into()));
    l_top.insert("opacity".into(), Value::Real(0.5));
    l_top.insert("hidden".into(), Value::Boolean(false));
    l_top.insert("extendedBlend".into(), Value::Integer(1i64.into()));
    objects.push(Value::Dictionary(l_top));

    let mut l_bot = Dictionary::new();
    l_bot.insert("UUID".into(), Value::String("LAYER-BOT".into()));
    l_bot.insert("name".into(), Value::String("Base Fill".into()));
    l_bot.insert("opacity".into(), Value::Real(1.0));
    l_bot.insert("hidden".into(), Value::Boolean(false));
    l_bot.insert("extendedBlend".into(), Value::Integer(0i64.into()));
    objects.push(Value::Dictionary(l_bot));

    let mut top_dict = Dictionary::new();
    top_dict.insert("root".into(), Value::Uid(Uid::new(1)));

    let mut root = Dictionary::new();
    root.insert("$archiver".into(), Value::String("NSKeyedArchiver".into()));
    root.insert("$top".into(), Value::Dictionary(top_dict));
    root.insert("$objects".into(), Value::Array(objects));

    let mut plist_bytes = Vec::new();
    plist::to_writer_binary(&mut plist_bytes, &Value::Dictionary(root)).unwrap();

    let mut zip_buf = Cursor::new(Vec::new());
    {
        let mut zw = ZipWriter::new(&mut zip_buf);
        let opts = SimpleFileOptions::default();

        zw.start_file("QuickLook/Thumbnail.png", opts).unwrap();
        zw.write_all(&thumb_png).unwrap();

        zw.start_file("Document.archive", opts).unwrap();
        zw.write_all(&plist_bytes).unwrap();

        zw.start_file("LAYER-BOT/0~0.lz4", opts).unwrap();
        zw.write_all(&lz4_flex::block::compress(&bottom_rgba)).unwrap();

        zw.start_file("LAYER-TOP/0~0.lz4", opts).unwrap();
        zw.write_all(&lz4_flex::block::compress(&top_rgba)).unwrap();

        zw.finish().unwrap();
    }
    zip_buf.into_inner()
}

#[test]
fn synthetic_procreate_matches_embedded_thumbnail() {
    let raw = build_synthetic_procreate_bytes();
    let mut archive = ProcreateArchive::open(Cursor::new(raw)).unwrap();
    let thumb_bytes = archive.thumbnail_png().unwrap().expect("missing thumbnail");
    let expected = image::load_from_memory(&thumb_bytes).unwrap().to_rgba8();

    let doc = archive.parse_document().unwrap();
    let rendered = composite_document(&mut archive, &doc);
    let mae = mean_abs_error(&rendered, &expected);

    assert!(mae <= 1.0, "Synthetic golden diff too high: MAE = {mae:.3}");
}

#[test]
#[ignore = "Set PROCREATE_FIXTURE_DIR to a folder of real .procreate files and run with --ignored"]
fn real_fixtures_match_thumbnails() {
    let dir = PathBuf::from(
        std::env::var("PROCREATE_FIXTURE_DIR")
            .expect("Set PROCREATE_FIXTURE_DIR=/path/to/samples"),
    );

    let mut checked = BTreeMap::new();
    for entry in std::fs::read_dir(&dir).unwrap() {
        let path = entry.unwrap().path();
        if path.extension().and_then(|e| e.to_str()) != Some("procreate") {
            continue;
        }

        let file = File::open(&path).unwrap();
        let mut archive = ProcreateArchive::open(BufReader::new(file)).unwrap();
        let Some(thumb_bytes) = archive.thumbnail_png().unwrap() else {
            continue;
        };
        let thumb = image::load_from_memory(&thumb_bytes).unwrap().to_rgba8();
        let doc = archive.parse_document().unwrap();
        let full = composite_document(&mut archive, &doc);
        let scaled = image::imageops::resize(&full, thumb.width(), thumb.height(), FilterType::Triangle);

        let mae = mean_abs_error(&scaled, &thumb);
        checked.insert(path.file_name().unwrap().to_string_lossy().to_string(), mae);

        assert!(
            mae < 8.0,
            "{}: composited render diverged from QuickLook thumbnail (MAE = {mae:.2})",
            path.display()
        );
    }

    assert!(!checked.is_empty(), "No .procreate files found in {}", dir.display());
    for (name, mae) in checked {
        println!("PASS {name}: MAE = {mae:.2}");
    }
}
