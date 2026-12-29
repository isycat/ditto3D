//! The public API: open a .sbsar, inspect its graphs, set parameters, render outputs.
//!
//! ```no_run
//! use open_sbsar::{Package, Parameters, Renderer, Value};
//! let package = Package::from_bytes(&std::fs::read("material.sbsar")?)?;
//! let graph = &package.graphs()[0];
//! let mut params = Parameters::new();
//! params.set("$outputsize", Value::Int(vec![10, 10])); // log2 sizes: 1024 x 1024
//! params.set("$randomseed", Value::Int(vec![7]));
//! for out in Renderer::default().render(graph, &params, None, &mut |_, _| {})? {
//!     println!("{} {}x{} {:?}", out.identifier, out.width, out.height, out.format);
//! }
//! # Ok::<(), Box<dyn std::error::Error>>(())
//! ```
use crate::image::Image;
use crate::package::{self, InputInfo, OutputInfo};
use crate::program::Program;

/// Errors of this library.
#[derive(Debug, Clone)]
pub struct Error(pub String);
impl std::fmt::Display for Error {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(&self.0)
    }
}
impl std::error::Error for Error {}
impl From<String> for Error {
    fn from(s: String) -> Self {
        Error(s)
    }
}
impl From<&str> for Error {
    fn from(s: &str) -> Self {
        Error(s.into())
    }
}
pub type Result<T> = std::result::Result<T, Error>;

/// A .sbsar archive: one or more graphs.
pub struct Package {
    graphs: Vec<Graph>,
}

impl Package {
    /// Read a .sbsar from memory.
    pub fn from_bytes(bytes: &[u8]) -> Result<Package> {
        // reading a damaged program can panic, as rendering one can
        std::panic::catch_unwind(|| {
            let graphs = package::read_archive(bytes)?.into_iter().map(|g| Graph::new(g.path, g.asm, g.xml)).collect::<Result<Vec<_>>>()?;
            Ok(Package { graphs })
        })
        .unwrap_or_else(|_| Err("a damaged program".into()))
    }
    pub fn graphs(&self) -> &[Graph] {
        &self.graphs
    }
}

/// One compiled graph: its program, inputs and outputs.
pub struct Graph {
    path: String,
    program: Program,
    xml: String,
    label: Option<String>,
    inputs: Vec<InputInfo>,
    outputs: Vec<OutputInfo>,
}

impl Graph {
    fn new(path: String, asm: Vec<u8>, xml: String) -> Result<Graph> {
        let program = Program::parse(asm)?;
        let (label, inputs, mut outputs) = package::metadata(&xml);
        // outputs the program has but the XML does not describe (or no XML at all)
        let names = package::output_names(&xml);
        for o in &program.outputs {
            if !outputs.iter().any(|x| x.uid == o.uid) {
                let identifier = names.iter().find(|(u, _)| *u == o.uid).map_or(o.uid.to_string(), |(_, n)| n.clone());
                outputs.push(OutputInfo { identifier, uid: o.uid, label: None, group: None, usages: vec![], colorspace: None, is_image: true });
            }
        }
        outputs.retain(|x| program.outputs.iter().any(|o| o.uid == x.uid));
        Ok(Graph { path, program, xml, label, inputs, outputs })
    }
    /// The XML description, empty when the archive has none.
    pub fn description(&self) -> &str {
        &self.xml
    }
    /// Path of the program inside the archive.
    pub fn path(&self) -> &str {
        &self.path
    }
    pub fn label(&self) -> Option<&str> {
        self.label.as_deref()
    }
    /// The format version of the compiled program (2..9 are known).
    pub fn format_version(&self) -> u32 {
        self.program.version
    }
    /// Graph inputs (parameters and image inputs), as described by the XML.
    pub fn inputs(&self) -> &[InputInfo] {
        &self.inputs
    }
    /// Graph outputs. `is_image` is false for value outputs (numbers, not textures).
    pub fn outputs(&self) -> &[OutputInfo] {
        &self.outputs
    }
    /// The storage format and channel count an output is computed in.
    pub fn output_format(&self, identifier: &str) -> Option<(PixelFormat, usize)> {
        let info = self.outputs.iter().find(|o| o.identifier == identifier)?;
        let o = self.program.outputs.iter().find(|o| o.uid == info.uid)?;
        let n = self.program.nodes.get(o.node)?;
        Some((PixelFormat::from_storage(n.format()), if n.color { 4 } else { 1 }))
    }
}

/// A parameter value.
#[derive(Clone, Debug, PartialEq)]
pub enum Value {
    Float(Vec<f32>),
    Int(Vec<i32>),
    Bool(bool),
    String(String),
}

/// Pixel storage of an image.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum PixelFormat {
    /// 8-bit unsigned normalized
    U8,
    /// 16-bit unsigned normalized
    U16,
    /// IEEE half float
    F16,
    /// IEEE single float
    F32,
}
impl PixelFormat {
    fn from_storage(f: u32) -> PixelFormat {
        match f {
            0 => PixelFormat::U8,
            1 => PixelFormat::U16,
            2 => PixelFormat::F16,
            _ => PixelFormat::F32,
        }
    }
    /// Bytes per channel.
    pub fn bytes(self) -> usize {
        match self {
            PixelFormat::U8 => 1,
            PixelFormat::U16 | PixelFormat::F16 => 2,
            PixelFormat::F32 => 4,
        }
    }
}

/// An image passed to an image input of a graph.
#[derive(Clone, Debug)]
pub struct InputImage {
    pub width: usize,
    pub height: usize,
    /// 1 (gray) or 4 (RGBA)
    pub channels: usize,
    /// pixel values in 0..1 (HDR allowed), row-major, `width * height * channels` values
    pub data: Vec<f32>,
    /// the storage of the source file: `U8` / `U16` values are the integer codes divided by
    /// 255 / 65535 and are interpolated as integers when the image is resized, `F16` / `F32`
    /// as floats
    pub storage: PixelFormat,
}

/// Input values for a render. Inputs that are not set keep the graph's defaults.
#[derive(Clone, Debug, Default)]
pub struct Parameters {
    values: Vec<(String, Value)>,
    images: Vec<(String, InputImage)>,
}
impl Parameters {
    pub fn new() -> Self {
        Self::default()
    }
    /// Set an input by identifier (e.g. `$outputsize`, `$randomseed`, or a graph parameter).
    pub fn set(&mut self, identifier: &str, value: Value) -> &mut Self {
        self.values.retain(|(i, _)| i != identifier);
        self.values.push((identifier.to_string(), value));
        self
    }
    /// Connect an image input (the graph-input nodes read it, resized to their size as
    /// Substance does).
    pub fn set_image(&mut self, identifier: &str, image: InputImage) -> &mut Self {
        self.images.retain(|(i, _)| i != identifier);
        self.images.push((identifier.to_string(), image));
        self
    }
}

/// One rendered output, in the format the graph computes it in.
#[derive(Clone, Debug)]
pub struct OutputImage {
    pub identifier: String,
    pub uid: u32,
    pub width: usize,
    pub height: usize,
    /// 1 (gray) or 4 (RGBA)
    pub channels: usize,
    pub format: PixelFormat,
    /// row-major pixels, `width * height * channels` values of `format`, little endian
    pub data: Vec<u8>,
    /// the same pixels as f32 (exact for every format)
    values: Vec<f32>,
}

impl OutputImage {
    fn new(identifier: String, uid: u32, img: &Image, format: PixelFormat) -> OutputImage {
        use rayon::prelude::*;
        let channels = if img.color { 4 } else { 1 };
        let values: Vec<f32> = if img.color {
            let n = img.px.len() * 4;
            let mut out = Vec::with_capacity(n);
            // SAFETY: `[f32; 4]` has identical layout to 4 contiguous `f32`s; `copy_nonoverlapping` initializes all `n` floats.
            unsafe {
                std::ptr::copy_nonoverlapping(img.px.as_ptr().cast::<f32>(), out.as_mut_ptr(), n);
                out.set_len(n);
            }
            out
        } else if img.px.len() >= 16_384 {
            img.px.par_iter().map(|p| p[0]).collect()
        } else {
            img.px.iter().map(|p| p[0]).collect()
        };
        let bpc = format.bytes();
        let data_len = values.len() * bpc;
        let mut data = Vec::with_capacity(data_len);
        // SAFETY: `u8` is `Copy`; every byte in `0..data_len` is initialized in the match below.
        unsafe { data.set_len(data_len) };
        match format {
            // stored values are exact multiples of 1/255 and 1/65535
            PixelFormat::U8 => {
                if values.len() >= 16_384 {
                    data.par_chunks_mut(16_384).zip(values.par_chunks(16_384)).for_each(|(dst, src)| {
                        for (d, &v) in dst.iter_mut().zip(src) {
                            *d = (v.clamp(0.0, 1.0) * 255.0).round() as u8;
                        }
                    });
                } else {
                    for (d, &v) in data.iter_mut().zip(&values) {
                        *d = (v.clamp(0.0, 1.0) * 255.0).round() as u8;
                    }
                }
            }
            PixelFormat::U16 => {
                if values.len() >= 16_384 {
                    data.par_chunks_mut(16_384 * 2).zip(values.par_chunks(16_384)).for_each(|(dst, src)| {
                        for (d, &v) in dst.chunks_exact_mut(2).zip(src) {
                            d.copy_from_slice(&((v.clamp(0.0, 1.0) * 65535.0).round() as u16).to_le_bytes());
                        }
                    });
                } else {
                    for (d, &v) in data.chunks_exact_mut(2).zip(&values) {
                        d.copy_from_slice(&((v.clamp(0.0, 1.0) * 65535.0).round() as u16).to_le_bytes());
                    }
                }
            }
            PixelFormat::F16 => {
                if values.len() >= 16_384 {
                    data.par_chunks_mut(16_384 * 2).zip(values.par_chunks(16_384)).for_each(|(dst, src)| {
                        for (d, &v) in dst.chunks_exact_mut(2).zip(src) {
                            d.copy_from_slice(&f32_to_f16(v).to_le_bytes());
                        }
                    });
                } else {
                    for (d, &v) in data.chunks_exact_mut(2).zip(&values) {
                        d.copy_from_slice(&f32_to_f16(v).to_le_bytes());
                    }
                }
            }
            PixelFormat::F32 => {
                if cfg!(target_endian = "little") {
                    // SAFETY: on little-endian targets, `f32` bytes match `to_le_bytes()`.
                    unsafe {
                        std::ptr::copy_nonoverlapping(values.as_ptr().cast::<u8>(), data.as_mut_ptr(), data_len);
                    }
                } else {
                    for (d, &v) in data.chunks_exact_mut(4).zip(&values) {
                        d.copy_from_slice(&v.to_le_bytes());
                    }
                }
            }
        }
        OutputImage { identifier, uid, width: img.w, height: img.h, channels, format, data, values }
    }
    /// Pixel values as f32, `width * height * channels`.
    pub fn as_f32(&self) -> &[f32] {
        &self.values
    }
    /// RGBA f32 (gray expanded, alpha 1).
    pub fn to_rgba_f32(&self) -> Vec<f32> {
        use rayon::prelude::*;
        if self.channels == 4 {
            return self.values.clone();
        }
        let n = self.values.len();
        let mut out = Vec::with_capacity(n * 4);
        // SAFETY: `f32` is `Copy`; every slot `0..n * 4` is written below.
        unsafe { out.set_len(n * 4) };
        if n >= 16_384 {
            out.par_chunks_mut(16_384 * 4).zip(self.values.par_chunks(16_384)).for_each(|(dst, src)| {
                for (d, &g) in dst.chunks_exact_mut(4).zip(src) {
                    d[0] = g; d[1] = g; d[2] = g; d[3] = 1.0;
                }
            });
        } else {
            for (d, &g) in out.chunks_exact_mut(4).zip(&self.values) {
                d[0] = g; d[1] = g; d[2] = g; d[3] = 1.0;
            }
        }
        out
    }
    /// RGBA 16-bit, converted as Substance's renderer writes 16-bit images.
    pub fn to_rgba16(&self) -> Vec<u16> {
        use rayon::prelude::*;
        let n_px = self.width * self.height;
        let out_len = n_px * 4;
        let mut out = Vec::with_capacity(out_len);
        // SAFETY: `u16` is `Copy`; every slot is written below.
        unsafe { out.set_len(out_len) };
        if self.channels == 4 {
            if out_len >= 16_384 {
                out.par_chunks_mut(16_384).zip(self.values.par_chunks(16_384)).for_each(|(dst, src)| {
                    for (d, &v) in dst.iter_mut().zip(src) {
                        *d = crate::image::unorm(v, 16) as u16;
                    }
                });
            } else {
                for (d, &v) in out.iter_mut().zip(&self.values) {
                    *d = crate::image::unorm(v, 16) as u16;
                }
            }
        } else {
            let one = crate::image::unorm(1.0, 16) as u16;
            if n_px >= 16_384 {
                out.par_chunks_mut(16_384 * 4).zip(self.values.par_chunks(16_384)).for_each(|(dst, src)| {
                    for (d, &g) in dst.chunks_exact_mut(4).zip(src) {
                        let u = crate::image::unorm(g, 16) as u16;
                        d[0] = u; d[1] = u; d[2] = u; d[3] = one;
                    }
                });
            } else {
                for (d, &g) in out.chunks_exact_mut(4).zip(&self.values) {
                    let u = crate::image::unorm(g, 16) as u16;
                    d[0] = u; d[1] = u; d[2] = u; d[3] = one;
                }
            }
        }
        out
    }
    /// RGBA 8-bit, converted as Substance stores 8-bit images.
    pub fn to_rgba8(&self) -> Vec<u8> {
        use rayon::prelude::*;
        let n_px = self.width * self.height;
        let out_len = n_px * 4;
        let mut out = Vec::with_capacity(out_len);
        // SAFETY: `u8` is `Copy`; every slot is written below.
        unsafe { out.set_len(out_len) };
        if self.channels == 4 {
            if out_len >= 16_384 {
                out.par_chunks_mut(16_384).zip(self.values.par_chunks(16_384)).for_each(|(dst, src)| {
                    for (d, &v) in dst.iter_mut().zip(src) {
                        *d = crate::image::unorm(v, 8) as u8;
                    }
                });
            } else {
                for (d, &v) in out.iter_mut().zip(&self.values) {
                    *d = crate::image::unorm(v, 8) as u8;
                }
            }
        } else {
            let one = crate::image::unorm(1.0, 8) as u8;
            if n_px >= 16_384 {
                out.par_chunks_mut(16_384 * 4).zip(self.values.par_chunks(16_384)).for_each(|(dst, src)| {
                    for (d, &g) in dst.chunks_exact_mut(4).zip(src) {
                        let u = crate::image::unorm(g, 8) as u8;
                        d[0] = u; d[1] = u; d[2] = u; d[3] = one;
                    }
                });
            } else {
                for (d, &g) in out.chunks_exact_mut(4).zip(&self.values) {
                    let u = crate::image::unorm(g, 8) as u8;
                    d[0] = u; d[1] = u; d[2] = u; d[3] = one;
                }
            }
        }
        out
    }
}

/// IEEE half bits of an f32 (round to nearest even; exact for values already stored as half).
fn f32_to_f16(v: f32) -> u16 {
    let b = v.to_bits();
    let sign = ((b >> 16) & 0x8000) as u16;
    let exp = ((b >> 23) & 0xFF) as i32;
    let man = b & 0x7F_FFFF;
    if exp == 0xFF {
        return sign | 0x7C00 | if man != 0 { 0x200 } else { 0 };
    }
    let e = exp - 127 + 15;
    if e >= 0x1F {
        return sign | 0x7C00;
    }
    if e <= 0 {
        if e < -10 {
            return sign;
        }
        let m = man | 0x80_0000;
        let shift = (14 - e) as u32;
        let half = m >> shift;
        let rem = m & ((1 << shift) - 1);
        let mid = 1 << (shift - 1);
        let r = if rem > mid || (rem == mid && half & 1 == 1) { half + 1 } else { half };
        return sign | r as u16;
    }
    let half = ((e as u32) << 10) | (man >> 13);
    let rem = man & 0x1FFF;
    let r = if rem > 0x1000 || (rem == 0x1000 && half & 1 == 1) { half + 1 } else { half };
    sign | r as u16
}

/// Renders graphs.
#[derive(Default)]
pub struct Renderer {
    /// Warnings of the last render (unsupported features, ignored inputs).
    pub warnings: Vec<String>,
}

impl Renderer {
    /// Render `outputs` (identifiers; `None`: every image output) of a graph.
    /// `progress` is told before each step how many of how many are done.
    pub fn render(
        &mut self,
        graph: &Graph,
        params: &Parameters,
        outputs: Option<&[&str]>,
        progress: &mut dyn FnMut(usize, usize),
    ) -> Result<Vec<OutputImage>> {
        let wanted: Vec<&OutputInfo> = match outputs {
            None => graph.outputs.iter().filter(|o| o.is_image).collect(),
            Some(ids) => ids
                .iter()
                .map(|id| graph.outputs.iter().find(|o| o.identifier == *id).ok_or_else(|| Error(format!("no output {id}"))))
                .collect::<Result<_>>()?,
        };
        let mut warnings = vec![];
        let mut rt = crate::ops::Runtime::new(&graph.program);
        // parameters
        for (uid, s) in package::string_defaults(&graph.xml) {
            rt.strings.insert(uid, s);
        }
        let uids = package::input_uids(&graph.xml);
        for (id, value) in &params.values {
            let Some(uid) = uids.iter().find(|(i, _)| i == id).map(|(_, u)| *u) else {
                warnings.push(format!("no input {id}: ignored"));
                continue;
            };
            let v = match value {
                Value::String(s) => {
                    rt.strings.insert(uid, s.clone());
                    continue;
                }
                Value::Bool(b) => crate::vm::Value::int(&[*b as i32]),
                Value::Int(v) => crate::vm::Value::int(&v[..v.len().min(4)]),
                Value::Float(v) => crate::vm::Value::float(&v[..v.len().min(4)]),
            };
            // an int input given floats (or the reverse) is converted to the input's type
            let v = match (rt.inputs.get(&uid), v) {
                (Some(crate::vm::Value::I(..)), crate::vm::Value::F(n, a)) => crate::vm::Value::I(n, a.map(|x| x as i32)),
                (Some(crate::vm::Value::F(..)), crate::vm::Value::I(n, a)) => crate::vm::Value::F(n, a.map(|x| x as f32)),
                (_, v) => v,
            };
            rt.inputs.insert(uid, v);
        }
        for (id, im) in &params.images {
            let Some(uid) = uids.iter().find(|(i, _)| i == id).map(|(_, u)| *u) else {
                warnings.push(format!("no input {id}: ignored"));
                continue;
            };
            let ch = im.channels;
            if !(ch == 1 || ch == 4) || im.data.len() != im.width * im.height * ch || im.width == 0 || im.height == 0 {
                warnings.push(format!("image input {id}: expected width * height * channels (1 or 4) values: ignored"));
                continue;
            }
            // SAFETY: every pixel in `img.px` is written below before reading.
            let mut img = unsafe { crate::image::Image::new_uninit(im.width, im.height, ch == 4) };
            if ch == 4 {
                // SAFETY: `im.data.len() == img.px.len() * 4` and `[f32; 4]` has identical layout to 4 contiguous `f32`s.
                unsafe {
                    std::ptr::copy_nonoverlapping(im.data.as_ptr(), img.px.as_mut_ptr().cast::<f32>(), im.data.len());
                }
            } else if img.px.len() >= 16_384 {
                use rayon::prelude::*;
                img.px.par_iter_mut().zip(&im.data).for_each(|(q, &g)| {
                    *q = crate::image::Image::gray(g);
                });
            } else {
                for (q, &g) in img.px.iter_mut().zip(&im.data) {
                    *q = crate::image::Image::gray(g);
                }
            }
            let fmt = match im.storage { PixelFormat::U8 => 0, PixelFormat::U16 => 1, PixelFormat::F16 | PixelFormat::F32 => 3 };
            rt.set_image(uid, img, fmt);
        }
        let nodes: Vec<(usize, &OutputInfo)> = wanted
            .iter()
            .filter_map(|o| graph.program.outputs.iter().find(|p| p.uid == o.uid).map(|p| (p.node, *o)))
            .collect();
        let targets: Vec<usize> = nodes.iter().map(|(k, _)| *k).collect();
        // the engine reports internal failures by panicking: turn them into errors
        let run = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
            rt.run_for(&targets, progress);
            let mut out = Vec::new();
            for (k, o) in &nodes {
                let img = rt.images[*k].as_ref().ok_or_else(|| Error(format!("output {} not computed", o.identifier)))?;
                let format = PixelFormat::from_storage(graph.program.nodes[*k].format());
                out.push(OutputImage::new(o.identifier.clone(), o.uid, img, format));
            }
            Ok::<_, Error>(out)
        }));
        for (_, why) in &rt.unsupported {
            if !warnings.iter().any(|w| w.ends_with(why.as_str())) {
                warnings.push(format!("unsupported: {why}"));
            }
        }
        self.warnings = warnings;
        match run {
            Ok(r) => r,
            Err(p) => {
                let msg = p.downcast_ref::<String>().cloned().or_else(|| p.downcast_ref::<&str>().map(|s| s.to_string())).unwrap_or_default();
                Err(Error(format!("render failed: {msg}")))
            }
        }
    }
}
