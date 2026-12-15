use thiserror::Error;

#[derive(Debug, Error)]
pub enum ImportError {
    #[error("I/O error: {0}")]
    Io(#[from] std::io::Error),

    #[error("ZIP archive error: {0}")]
    Zip(#[from] zip::result::ZipError),

    #[error("binary plist parse error: {0}")]
    Plist(#[from] plist::Error),

    #[error("required archive entry missing: {0}")]
    MissingEntry(&'static str),

    #[error("malformed Document.archive: {0}")]
    InvalidArchive(String),

    #[error("tile decompression failed ({codec}): {detail}")]
    ChunkDecode { codec: &'static str, detail: String },
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ImportWarning {
    UnmappedBlendMode { layer: String, raw_id: i64 },
    RasterizedFallback { layer: String, feature: &'static str },
    UnsupportedColorProfile(String),
    CorruptChunkSkipped { layer: String, col: u32, row: u32, reason: String },
}
