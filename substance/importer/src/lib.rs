//! Reads a compiled Substance graph (`.sbsar`): what it holds and which settings it has, and the pictures it makes.
//!
//! A question and an answer have the same form: the length of a JSON text (four bytes, little endian), the text, and
//! then the pixels that the text points into.

mod describe;
mod render;
#[cfg(target_arch = "wasm32")]
mod web;

use serde::{Deserialize, Serialize};

pub use describe::{Choice, Description, Graph, Kind, Output, Preset, Setting};
pub use render::{Picture, Pictures, Render};

/// What to do with a file.
#[derive(Deserialize)]
#[serde(tag = "do", rename_all = "camelCase")]
pub enum Question {
    Describe,
    Render(Render),
}

/// Why there is no answer. The detail is for a bug report, not for the user.
#[derive(Debug, Serialize)]
#[serde(tag = "failed", content = "detail", rename_all = "camelCase")]
pub enum Failure {
    /// The question is not one this program knows.
    Question(String),
    /// Not a Substance archive, or a damaged one.
    Unreadable(String),
    /// The archive could be read, but the graph could not be computed.
    Render(String),
}

/// Answers `question` about the archive `file`. `progress` is told how many of how many steps are done.
pub fn answer(question: &[u8], file: &[u8], progress: &mut dyn FnMut(usize, usize)) -> Vec<u8> {
    match reply(question, file, progress) {
        Ok(message) => message,
        Err(failure) => message(&failure, &[]),
    }
}

fn reply(question: &[u8], file: &[u8], progress: &mut dyn FnMut(usize, usize)) -> Result<Vec<u8>, Failure> {
    let (text, pixels) = split(question).ok_or_else(|| Failure::Question("cut off".into()))?;
    let question = serde_json::from_slice(text).map_err(|e| Failure::Question(e.to_string()))?;
    let package = open_sbsar::Package::from_bytes(file).map_err(|e| Failure::Unreadable(e.to_string()))?;
    match question {
        Question::Describe => Ok(message(&describe::describe(&package), &[])),
        Question::Render(render) => {
            let (pictures, pixels) = render::render(&package, &render, pixels, progress)?;
            Ok(message(&pictures, &pixels))
        }
    }
}

/// The text and the pixels of a message.
pub fn split(message: &[u8]) -> Option<(&[u8], &[u8])> {
    let (length, rest) = message.split_first_chunk::<4>()?;
    rest.split_at_checked(u32::from_le_bytes(*length) as usize)
}

/// A message of `text` and `pixels`.
pub fn message(text: &impl Serialize, pixels: &[u8]) -> Vec<u8> {
    let text = serde_json::to_vec(text).expect("plain structures always become JSON");
    let mut message = Vec::with_capacity(4 + text.len() + pixels.len());
    message.extend_from_slice(&(text.len() as u32).to_le_bytes());
    message.extend_from_slice(&text);
    message.extend_from_slice(pixels);
    message
}
