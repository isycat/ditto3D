//! Answers a question about a `.sbsar`, for ditto3D, which stops this program to cancel.
//!
//! Standard input: the length of the question (four bytes, little endian), the question, and the file up to the end.
//! Standard output: for every step a 1 and two numbers of four bytes, how many steps are done and how many there are.
//! Then a 2 and the answer up to the end.

use std::alloc::{GlobalAlloc, Layout, System};
use std::io::{Read, Write};
use std::sync::atomic::{AtomicUsize, Ordering};
use std::time::Duration;

/// The most memory a graph may take.
const MOST_MEMORY: usize = 6 << 30;
/// The longest a graph may take, for when nobody is left to stop the program.
const LONGEST: Duration = Duration::from_secs(30 * 60);

const STEP: u8 = 1;
const ANSWER: u8 = 2;

const FAILED: i32 = 1;
const OUT_OF_MEMORY: i32 = 3;
const OUT_OF_TIME: i32 = 4;

/// Ends the program instead of filling the computer's memory: a damaged file can ask for any amount.
struct Limited;

static USED: AtomicUsize = AtomicUsize::new(0);

// SAFETY: the system's allocator does the work; this only counts.
unsafe impl GlobalAlloc for Limited {
    unsafe fn alloc(&self, layout: Layout) -> *mut u8 {
        if USED.fetch_add(layout.size(), Ordering::Relaxed) + layout.size() > MOST_MEMORY {
            std::process::exit(OUT_OF_MEMORY);
        }
        // SAFETY: the caller's promise about `layout` is passed on
        let at = unsafe { System.alloc(layout) };
        if at.is_null() {
            std::process::exit(OUT_OF_MEMORY);
        }
        at
    }

    unsafe fn dealloc(&self, at: *mut u8, layout: Layout) {
        USED.fetch_sub(layout.size(), Ordering::Relaxed);
        // SAFETY: the caller's promise about `at` and `layout` is passed on
        unsafe { System.dealloc(at, layout) }
    }
}

#[global_allocator]
static MEMORY: Limited = Limited;

fn main() {
    // the engine panics on what it can't do, which becomes an answer
    std::panic::set_hook(Box::new(|_| {}));
    std::thread::spawn(|| {
        std::thread::sleep(LONGEST);
        std::process::exit(OUT_OF_TIME);
    });
    if run().is_err() {
        std::process::exit(FAILED);
    }
}

fn run() -> std::io::Result<()> {
    let mut input = Vec::new();
    std::io::stdin().read_to_end(&mut input)?;
    let (question, file) = ditto3d_substance::split(&input).ok_or(std::io::ErrorKind::UnexpectedEof)?;
    let mut output = std::io::stdout();
    let answer = ditto3d_substance::answer(question, file, &mut |done, all| {
        let mut step = [STEP; 9];
        step[1..5].copy_from_slice(&(done as u32).to_le_bytes());
        step[5..].copy_from_slice(&(all as u32).to_le_bytes());
        if output.write_all(&step).and_then(|()| output.flush()).is_err() {
            std::process::exit(FAILED); // ditto3D is gone
        }
    });
    output.write_all(&[ANSWER])?;
    output.write_all(&answer)?;
    output.flush()
}
