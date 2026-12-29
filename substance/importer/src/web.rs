//! What the browser's worker calls. The worker is thrown away when a call fails.

use std::cell::RefCell;

#[link(wasm_import_module = "env")]
unsafe extern "C" {
    fn progress(done: u32, all: u32);
}

thread_local! {
    static ANSWER: RefCell<Vec<u8>> = const { RefCell::new(Vec::new()) };
}

/// Room for `length` bytes, which `substance_answer` takes back.
#[unsafe(no_mangle)]
extern "C" fn substance_room(length: usize) -> *mut u8 {
    Box::into_raw(vec![0u8; length].into_boxed_slice()).cast()
}

/// Answers a question about a file, both in room from `substance_room`, and gives the answer's length.
///
/// # Safety
/// The addresses and lengths are those of two calls to `substance_room`, each used once.
#[unsafe(no_mangle)]
unsafe extern "C" fn substance_answer(question: *mut u8, question_length: usize, file: *mut u8, file_length: usize) -> usize {
    // SAFETY: as above
    let [question, file] =
        [(question, question_length), (file, file_length)].map(|(at, length)| unsafe { Box::from_raw(std::ptr::slice_from_raw_parts_mut(at, length)) });
    // SAFETY: the worker's function only posts a message
    let answer = crate::answer(&question, &file, &mut |done, all| unsafe { progress(done as u32, all as u32) });
    let length = answer.len();
    ANSWER.set(answer);
    length
}

/// Where the last answer is.
#[unsafe(no_mangle)]
extern "C" fn substance_answer_at() -> *const u8 {
    ANSWER.with_borrow(|answer| answer.as_ptr())
}
