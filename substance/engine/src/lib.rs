//! open-sbsar: a clean-room engine for compiled Substance archives (`.sbsar`).
//!
//! Open a package, inspect a graph's inputs and outputs, set parameters and render the outputs
//! on the processor. See [`Package`],
//! [`Parameters`] and [`Renderer`]; the format itself is specified in the repository's `docs/`.

mod api;
pub use api::{Error, Graph, InputImage, OutputImage, Package, Parameters, PixelFormat, Renderer, Result, Value};
pub use package::{InputInfo, InputKind, OutputInfo};

mod expf;
mod fxmap;
mod image;
mod jpeg;
mod ops;
mod package;
mod program;
mod sevenz;
mod text;
mod vm;

// They reach into the engine, so they are built as parts of it.
#[cfg(test)]
#[path = "../tests/compact.rs"]
mod compact;
#[cfg(test)]
#[path = "../tests/sevenz_hostile.rs"]
mod sevenz_hostile;
