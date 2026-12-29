//! `e^x` in single precision, the same on every machine.
//!
//! A Rust version of `math/expf.c` and `math/exp2f_data.c` (32 entry table, third order
//! polynomial) of Arm's optimized-routines, v25.01:
//! Copyright (c) 2017-2024, Arm Limited. SPDX-License-Identifier: MIT
//! The licence text is in `third-party/licenses/arm-optimized-routines.txt`.
//!
//! The sums and products are fused (`mul_add`), as a C compiler contracts them on processors that
//! have the instruction. Without it `mul_add` gives the same bits, only slower.

const N: u64 = 32;
const INV_LN2_N: f64 = f64::from_bits(0x3ff7_1547_652b_82fe) * N as f64;
const SHIFT: f64 = f64::from_bits(0x4338_0000_0000_0000);

/// The polynomial of 2^(r/N): 0x1.c6af84b912394p-5/N³, 0x1.ebfce50fac4f3p-3/N², 0x1.62e42ff0c52d6p-1/N.
const POLY: [f64; 3] = [
    f64::from_bits(0x3fac_6af8_4b91_2394) / (N * N * N) as f64,
    f64::from_bits(0x3fce_bfce_50fa_c4f3) / (N * N) as f64,
    f64::from_bits(0x3fe6_2e42_ff0c_52d6) / N as f64,
];

/// `TAB[i]` holds the bits of 2^(i/N) minus `i << (52 - 5)`.
const TAB: [u64; N as usize] = [
    0x3ff0000000000000, 0x3fefd9b0d3158574, 0x3fefb5586cf9890f, 0x3fef9301d0125b51,
    0x3fef72b83c7d517b, 0x3fef54873168b9aa, 0x3fef387a6e756238, 0x3fef1e9df51fdee1,
    0x3fef06fe0a31b715, 0x3feef1a7373aa9cb, 0x3feedea64c123422, 0x3feece086061892d,
    0x3feebfdad5362a27, 0x3feeb42b569d4f82, 0x3feeab07dd485429, 0x3feea47eb03a5585,
    0x3feea09e667f3bcd, 0x3fee9f75e8ec5f74, 0x3feea11473eb0187, 0x3feea589994cce13,
    0x3feeace5422aa0db, 0x3feeb737b0cdc5e5, 0x3feec49182a3f090, 0x3feed503b23e255d,
    0x3feee89f995ad3ad, 0x3feeff76f2fb5e47, 0x3fef199bdd85529c, 0x3fef3720dcef9069,
    0x3fef5818dcfba487, 0x3fef7c97337b9b5f, 0x3fefa4afa2a490da, 0x3fefd0765b6e4540,
];

/// ln(2^128): larger arguments overflow.
const OVERFLOW: f32 = f32::from_bits(0x42b1_7217);
/// ln(2^-150): smaller arguments round to zero.
const UNDERFLOW: f32 = f32::from_bits(0xc2cf_f1b4);

#[inline(always)]
fn compute(x: f32) -> f32 {
    // the negated test also takes a NaN
    if !(x.abs() < 88.0) {
        if x.is_nan() {
            return x + x;
        }
        if x > OVERFLOW {
            return f32::INFINITY;
        }
        if x < UNDERFLOW {
            return 0.0;
        }
    }
    // x·N/ln2 = k + r with r in [-1/2, 1/2] and a whole k
    let xd = f64::from(x);
    let shifted = INV_LN2_N.mul_add(xd, SHIFT);
    let ki = shifted.to_bits();
    let r = INV_LN2_N.mul_add(xd, -(shifted - SHIFT));
    // e^x = 2^(k/N) · 2^(r/N)
    let scale = f64::from_bits(TAB[(ki % N) as usize].wrapping_add(ki << (52 - 5)));
    let high = r.mul_add(POLY[0], POLY[1]);
    let low = r.mul_add(POLY[2], 1.0);
    (high.mul_add(r * r, low) * scale) as f32
}

#[cfg(target_arch = "x86_64")]
#[target_feature(enable = "fma")]
fn compute_fma(x: f32) -> f32 {
    compute(x)
}

/// `e^x`.
#[inline]
pub fn expf(x: f32) -> f32 {
    #[cfg(target_arch = "x86_64")]
    if std::is_x86_feature_detected!("fma") {
        // SAFETY: the processor has the instruction.
        return unsafe { compute_fma(x) };
    }
    compute(x)
}
