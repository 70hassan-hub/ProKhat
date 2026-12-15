use std::env;
use std::fs::{self, File};
use std::io::BufReader;
use std::path::PathBuf;
use std::time::Instant;

use procreate_import::{ImportWarning, LayerNode, ProcreateArchive, ProcreateDocument};

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let args: Vec<String> = env::args().collect();
    if args.len() < 2 {
        eprintln!("Usage: cargo run -p procreate-import --example inspect -- <file.procreate> [--save-thumb out.png]");
        std::process::exit(1);
    }

    let input_path = PathBuf::from(&args[1]);
    let thumb_out = args
        .windows(2)
        .find(|w| w[0] == "--save-thumb")
        .map(|w| PathBuf::from(&w[1]));

    let t_open = Instant::now();
    let file = File::open(&input_path)?;
    let mut archive = ProcreateArchive::open(BufReader::new(file))?;

    if let Some(png_bytes) = archive.thumbnail_png()? {
        let out_path = thumb_out.unwrap_or_else(|| {
            let stem = input_path.file_stem().and_then(|s| s.to_str()).unwrap_or("artwork");
            PathBuf::from(format!("{stem}_thumb.png"))
        });
        fs::write(&out_path, &png_bytes)?;
        println!(
            "Thumbnail: saved {} ({:.1} KB)",
            out_path.display(),
            png_bytes.len() as f64 / 1024.0
        );
    } else {
        println!("Thumbnail: none present in archive");
    }

    let t_meta = Instant::now();
    let doc = archive.parse_document()?;
    let meta_ms = t_meta.elapsed().as_secs_f64() * 1000.0;

    println!("\n=== Document Metadata ({meta_ms:.2} ms) ===");
    println!("Name:         {}", doc.name);
    println!("Canvas:       {} x {} px ({:.0} DPI)", doc.width, doc.height, doc.dpi);
    println!("Tile Size:    {} px", doc.tile_size);
    println!("Color Space:  {:?}", doc.color_profile);
    println!(
        "Orientation:  {} (flipH={}, flipV={})",
        doc.orientation, doc.flipped_horizontally, doc.flipped_vertically
    );
    println!(
        "Background:   rgba({:.2}, {:.2}, {:.2}, {:.2}) hidden={}",
        doc.background_color[0],
        doc.background_color[1],
        doc.background_color[2],
        doc.background_color[3],
        doc.background_hidden
    );

    println!("\n=== Layer Tree ===");
    print_layer_tree(&doc.layers, 0);

    let mut all_warnings: Vec<ImportWarning> = doc.warnings.clone();
    let mut total_tiles: usize = 0;
    let mut total_bytes: usize = 0;

    let t_tiles = Instant::now();
    benchmark_nodes(
        &mut archive,
        &doc,
        &doc.layers,
        &mut total_tiles,
        &mut total_bytes,
        &mut all_warnings,
    )?;
    let tile_secs = t_tiles.elapsed().as_secs_f64();
    let decoded_mb = total_bytes as f64 / (1024.0 * 1024.0);
    let mb_per_sec = if tile_secs > 0.0 { decoded_mb / tile_secs } else { 0.0 };

    println!("\n=== Tile Decode Benchmark ===");
    println!("Tiles decoded:  {total_tiles}");
    println!("Raw RGBA data:  {decoded_mb:.2} MB");
    println!("Decode time:    {:.2} ms ({mb_per_sec:.1} MB/s)", tile_secs * 1000.0);
    println!("Total elapsed:  {:.2} ms", t_open.elapsed().as_secs_f64() * 1000.0);

    if all_warnings.is_empty() {
        println!("\nWarnings: none");
    } else {
        println!("\n=== Compatibility Warnings ({}) ===", all_warnings.len());
        for w in &all_warnings {
            println!("  - {w:?}");
        }
    }

    Ok(())
}

fn print_layer_tree(nodes: &[LayerNode], depth: usize) {
    let indent = "  ".repeat(depth);
    for node in nodes {
        match node {
            LayerNode::Group { name, hidden, children } => {
                let flag = if *hidden { "[HIDDEN]" } else { "[GROUP]" };
                println!("{indent}{flag} {name} ({} items)", children.len());
                print_layer_tree(children, depth + 1);
            }
            LayerNode::Raster(l) => {
                let mut flags = String::new();
                if l.hidden { flags.push('H'); }
                if l.alpha_locked { flags.push('A'); }
                if l.clipped { flags.push('C'); }
                if l.is_reference { flags.push('R'); }
                if l.mask_uuid.is_some() { flags.push('M'); }
                if flags.is_empty() { flags.push('-'); }

                println!(
                    "{indent}[{flags}] \"{}\" | {:?} | {:.0}% | uuid={}",
                    l.name,
                    l.blend_mode,
                    l.opacity * 100.0,
                    l.uuid
                );
            }
        }
    }
}

fn benchmark_nodes(
    archive: &mut ProcreateArchive<BufReader<File>>,
    doc: &ProcreateDocument,
    nodes: &[LayerNode],
    total_tiles: &mut usize,
    total_bytes: &mut usize,
    warnings: &mut Vec<ImportWarning>,
) -> Result<(), Box<dyn std::error::Error>> {
    for node in nodes {
        match node {
            LayerNode::Group { children, .. } => {
                benchmark_nodes(archive, doc, children, total_tiles, total_bytes, warnings)?;
            }
            LayerNode::Raster(layer) => {
                let w = archive.stream_layer_tiles(doc, &layer.uuid, &layer.name, |tile| {
                    *total_tiles += 1;
                    *total_bytes += tile.rgba8.len();
                    Ok(())
                })?;
                warnings.extend(w);

                if let Some(mask_uuid) = &layer.mask_uuid {
                    let mask_label = format!("{} (Mask)", layer.name);
                    let mw = archive.stream_layer_tiles(doc, mask_uuid, &mask_label, |tile| {
                        *total_tiles += 1;
                        *total_bytes += tile.rgba8.len();
                        Ok(())
                    })?;
                    warnings.extend(mw);
                }
            }
        }
    }
    Ok(())
}
