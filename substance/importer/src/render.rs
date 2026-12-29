//! The pictures a graph makes with given settings.

use crate::Failure;
use open_sbsar::{InputImage, InputKind, Package, Parameters, PixelFormat, Renderer};
use serde::{Deserialize, Serialize};

/// The largest picture asked of a graph: 4096 pixels.
const LARGEST: u32 = 12;

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Render {
    #[serde(default)]
    pub graph: usize,
    /// Width and height as powers of two. A graph with a size of its own keeps that.
    pub size: [u32; 2],
    #[serde(default)]
    pub values: Vec<(String, Value)>,
    #[serde(default)]
    pub pictures: Vec<Picture>,
    /// The outputs to compute. Empty: all.
    #[serde(default)]
    pub outputs: Vec<String>,
}

/// A setting's value: one to four numbers, or a text.
#[derive(Clone, Debug, Deserialize, PartialEq, Serialize)]
#[serde(untagged)]
pub enum Value {
    Numbers(Vec<f64>),
    Text(String),
}

/// A picture in the pixels of a message, for a setting or from an output: rows from the top, one or four channels,
/// little endian. 8 and 16 bits reach from 0 to 1, 32 bits are floating point numbers.
#[derive(Debug, Deserialize, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Picture {
    pub id: String,
    pub width: usize,
    pub height: usize,
    pub channels: usize,
    pub bits: usize,
    /// Where its pixels start.
    pub offset: usize,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Pictures {
    pub pictures: Vec<Picture>,
    /// What the graph asks for that is not supported, in English for a bug report.
    pub warnings: Vec<String>,
}

pub fn render(package: &Package, ask: &Render, pixels: &[u8], progress: &mut dyn FnMut(usize, usize)) -> Result<(Pictures, Vec<u8>), Failure> {
    let graph = package.graphs().get(ask.graph).ok_or_else(|| Failure::Question(format!("no graph {}", ask.graph)))?;
    let kind = |id: &str| graph.inputs().iter().find(|i| i.identifier == id).map(|i| &i.kind);
    let mut parameters = Parameters::new();
    if kind("$outputsize").is_some() {
        parameters.set("$outputsize", open_sbsar::Value::Int(ask.size.map(|s| s.min(LARGEST) as i32).to_vec()));
    }
    for (id, value) in &ask.values {
        let value = match (kind(id), value) {
            (Some(InputKind::Int(_)), Value::Numbers(numbers)) => open_sbsar::Value::Int(numbers.iter().map(|n| *n as i32).collect()),
            (Some(InputKind::Float(_)), Value::Numbers(numbers)) => open_sbsar::Value::Float(numbers.iter().map(|n| *n as f32).collect()),
            (Some(InputKind::String), Value::Text(text)) => open_sbsar::Value::String(text.clone()),
            _ => continue, // of another version of the file
        };
        parameters.set(id, value);
    }
    for picture in &ask.pictures {
        parameters.set_image(&picture.id, input(picture, pixels).ok_or_else(|| Failure::Question(format!("picture {}", picture.id)))?);
    }
    let outputs: Vec<&str> = ask.outputs.iter().map(String::as_str).collect();
    let mut renderer = Renderer::default();
    let images = renderer
        .render(graph, &parameters, (!outputs.is_empty()).then_some(&outputs), progress)
        .map_err(|e| Failure::Render(e.to_string()))?;
    let total_bytes: usize = images
        .iter()
        .map(|image| if image.format == PixelFormat::F16 { image.as_f32().len() * 4 } else { image.data.len() })
        .sum();
    let mut data = Vec::with_capacity(total_bytes);
    let mut out_pictures = Vec::with_capacity(images.len());
    for image in images {
        let offset = data.len();
        let bits = match image.format {
            PixelFormat::U8 => 8,
            PixelFormat::U16 => 16,
            PixelFormat::F16 | PixelFormat::F32 => 32,
        };
        if image.format == PixelFormat::F16 {
            let floats = image.as_f32();
            if cfg!(target_endian = "little") {
                // SAFETY: on little-endian targets, `f32` slice bytes match `to_le_bytes()`.
                let raw = unsafe { std::slice::from_raw_parts(floats.as_ptr().cast::<u8>(), floats.len() * 4) };
                data.extend_from_slice(raw);
            } else {
                data.extend(floats.iter().flat_map(|v| v.to_le_bytes()));
            }
        } else {
            data.extend_from_slice(&image.data);
        }
        out_pictures.push(Picture { id: image.identifier, width: image.width, height: image.height, channels: image.channels, bits, offset });
    }
    Ok((Pictures { pictures: out_pictures, warnings: renderer.warnings }, data))
}

fn input(picture: &Picture, pixels: &[u8]) -> Option<InputImage> {
    let count = picture.width.checked_mul(picture.height)?.checked_mul(picture.channels)?;
    let bytes = pixels.get(picture.offset..)?.get(..count.checked_mul(picture.bits / 8)?)?;
    let (storage, data) = match picture.bits {
        8 => {
            let mut out = Vec::with_capacity(count);
            for &b in bytes {
                out.push(f32::from(b) * (1.0 / 255.0));
            }
            (PixelFormat::U8, out)
        }
        16 => {
            let mut out = Vec::with_capacity(count);
            for b in bytes.as_chunks().0 {
                out.push(f32::from(u16::from_le_bytes(*b)) * (1.0 / 65535.0));
            }
            (PixelFormat::U16, out)
        }
        32 => {
            let mut out: Vec<f32> = Vec::with_capacity(count);
            if cfg!(target_endian = "little") {
                // SAFETY: `bytes.len() == count * 4`; on little-endian targets raw bytes match `f32::from_le_bytes`.
                unsafe {
                    std::ptr::copy_nonoverlapping(bytes.as_ptr(), out.as_mut_ptr().cast::<u8>(), count * 4);
                    out.set_len(count);
                }
            } else {
                for b in bytes.as_chunks().0 {
                    out.push(f32::from_le_bytes(*b));
                }
            }
            (PixelFormat::F32, out)
        }
        _ => return None,
    };
    (matches!(picture.channels, 1 | 4) && count > 0)
        .then_some(InputImage { width: picture.width, height: picture.height, channels: picture.channels, data, storage })
}
