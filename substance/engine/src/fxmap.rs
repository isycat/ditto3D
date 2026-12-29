//! FX-Map: the quadrant tree (research/sbsar/NOTES.md, "FX-Map", "Random numbers", "FX-Map
//! roughness"). Measured: seeds of quadrant children, iterations and switches; the roughness
//! weights; the shapes of the common patterns. Geometry (offsets, sizes, rotation) follows the
//! probes in lab/py; anything not measured is marked TODO.

use crate::image::Image;
use crate::ops::{QUAD_A, QUAD_C, Runtime};
use crate::program::{Node, Program};
use crate::vm::{Env, Eval, Func, Value};

const M24: u32 = 0xFF_FFFF;
/// Quadrant children: c0 = M·p + I, c(k+1) = M·c(k) + I, per depth of the child (1-based).
const CHILD: [(u32, u32); 12] = [
    (1691414, 52627),
    (5547014, 52673),
    (1289321, 52711),
    (10611682, 52747),
    (2603697, 52807),
    (13013189, 52859),
    (14482087, 52249),
    (4839483, 52289),
    (3906728, 52321),
    (4193611, 52379),
    (4656553, 52453),
    (3558434, 52511),
];
const ITER: (u32, u32) = (8532665, 14533);
/// Random streams of the functions inside an FX-Map tree: each kind of function draws from its own
/// LCG x ← A·x + C (mod 2²⁴), x₀ = the node's seed, rand = (x >> 1)/2²³ (lab/py/slotlcg.py,
/// itercount*.py). Quadrant parameters in record order: opacity, branch offset, frame offset,
/// pattern size, rotation, suppl.
const SLOT_LCG: [(u32, u32); 6] = [(QUAD_A, QUAD_C), (14154961, 50989), (1823937, 50707), (5812301, 50411), (3470325, 50131), (12382630, 50647)];
/// An Iterate's count function and a Switch's selector.
const ITER_COUNT_LCG: (u32, u32) = (9501597, 50591);
/// Seed-slot functions (quadrant, Iterate) use the node-level stream and keep all 24 state bits;
/// a quadrant's image-index function has its own stream.
const SEED_SLOT_LCG: (u32, u32) = (16294893, 10493233);
const IMAGE_INDEX_LCG: (u32, u32) = (1664525, 7271263);
const SWITCH_LCG: (u32, u32) = (14464988, 50111);

/// The reference GPU's texture-derivative length, measured (scratch/fb/mipbisect.py: the mip level of a
/// rotated image stamp switches where this length, not the Euclidean one, crosses a half level):
/// length(a, b) = max·P(min/max), P from this table (r = min/max, P(r)), linear in between. Exact
/// would be √(1 + r²); the hardware's is about 1 + 0.342·r up to r ≈ 0.7, then steeper, 1.374 at r = 1.
const HW_LOD_P: [(f32, f32); 19] = [
    (0.00000, 1.00000), (0.04366, 1.01432), (0.08749, 1.02998), (0.13165, 1.04505), (0.17633, 1.06010), (0.22169, 1.07573), (0.26795, 1.09200), (0.31530, 1.10717), (0.36397, 1.12431), (0.41421, 1.14231), (0.46631, 1.16005), (0.52057, 1.17761), (0.57735, 1.19769), (0.63707, 1.21922), (0.70021, 1.23976), (0.76733, 1.26835), (0.83910, 1.30082), (0.91633, 1.33629), (1.00000, 1.37383),
];

/// Weight of the row length against the per-screen-axis length, by the rotation folded to 0–45°
/// (radians → weight), fitted to the 1.5:1, 2:1, 4:1 and 10:1 bisections (`scratch/fb/mipasp*.txt`):
/// 0 up to 27°, then ≈0.3 at 30°, 0.7 at 35°, 0.9 at 40°, 1 at 45°. Approximate: 1.1:1 stamps take
/// ≈0 at 30°, and 4:1 / 10:1 stamps at 45° take more than a level higher than this gives.
const ROW_BLEND: [(f32, f32); 7] = [(0.0, 0.0), (27.0, 0.0), (30.0, 0.3), (35.0, 0.7), (40.0, 0.89), (42.5, 0.94), (45.0, 1.0)];

fn row_blend(rad: f32) -> f32 {
    let d = rad.to_degrees().clamp(0.0, 45.0);
    let k = ROW_BLEND.iter().position(|&(x, _)| x >= d).unwrap_or(ROW_BLEND.len() - 1).max(1);
    let ((x0, w0), (x1, w1)) = (ROW_BLEND[k - 1], ROW_BLEND[k]);
    w0 + (w1 - w0) * (d - x0) / (x1 - x0)
}

fn hw_len(a: f32, b: f32) -> f32 {
    let (hi, lo) = (a.abs().max(b.abs()), a.abs().min(b.abs()));
    if hi == 0.0 {
        return 0.0;
    }
    let r = lo / hi;
    let k = HW_LOD_P.iter().position(|&(x, _)| x >= r).unwrap_or(HW_LOD_P.len() - 1).max(1);
    let ((x0, p0), (x1, p1)) = (HW_LOD_P[k - 1], HW_LOD_P[k]);
    hi * (p0 + (p1 - p0) * (r - x0) / (x1 - x0))
}

/// Exact half-turn matrices avoid moving nearest-filtered image coordinates across texel ties.
/// In multiwood 89, sin(-PI) in f32 selected a bright neighbouring row for half-turned stamps.
/// Both CPU sampling and the GPU's uploaded draw constants use this function. Coverage and
/// mip selection retain their independently measured rules.
fn sample_rotation(rot: f32, nearest_image: bool) -> (f32, f32) {
    // Do not generalize this to other cardinal angles or equivalent turns: the 14.1 Vulkan
    // interpolation ties at 0, quarter turns and 1.5 turns do not obey the same rule.
    if nearest_image && rot.abs() == 0.5 {
        return (-1.0, 0.0);
    }
    let a = -rot * std::f32::consts::TAU;
    (a.cos(), a.sin())
}

/// One pattern input's mip chain: full images (CPU render and functions that sample inputs), or
/// metadata only (GPU pattern path: level sizes, colour flag, graph node and deduplication key).
enum InputChain {
    Host(Vec<std::sync::Arc<Image>>),
}

impl InputChain {
    fn level_size(&self, level: usize) -> (usize, usize) {
        match self {
            InputChain::Host(v) => (v[level].w, v[level].h),
        }
    }
    fn color(&self) -> bool {
        match self {
            InputChain::Host(v) => v[0].color,
        }
    }
    fn host(&self) -> &[std::sync::Arc<Image>] {
        match self {
            InputChain::Host(v) => v,
        }
    }
}


/// What a parameter function of a tree node sees.
struct QuadEnv<'a> {
    rt: &'a Runtime<'a>,
    /// The FX-Map's pattern inputs: its functions can sample them (ops 51/52).
    inputs: &'a [std::sync::Arc<InputChain>],
    state: u32,
    number: f32,
    depth: f32,
    pos: [f32; 2],
    /// The LCG of this function's random stream (each kind of function has its own).
    lcg: (u32, u32),
    /// rand = state/2²⁴ (all 24 bits) instead of (state >> 1)/2²³.
    full_rand: bool,
    /// the last sampler's filter operand
    filter: u16,
    /// variable accesses, recorded for the parallel traversal
    track: Option<&'a std::cell::RefCell<VarTrack>>,
}

/// Variable slots a stretch of evaluations wrote, and read before writing them itself.
#[derive(Default, Clone)]
struct VarTrack {
    written: Vec<u16>,
    read_ext: Vec<u16>,
}

impl VarTrack {
    fn access(&mut self, slot: u16, write: bool) {
        if write {
            if !self.written.contains(&slot) {
                self.written.push(slot);
            }
        } else if !self.written.contains(&slot) && !self.read_ext.contains(&slot) {
            self.read_ext.push(slot);
        }
    }
}

impl Env for QuadEnv<'_> {
    fn input(&self, uid: u32) -> Value {
        self.rt.input(uid)
    }
    fn sysvar(&self, index: u16) -> Value {
        if let Some(v) = crate::ops::size_sysvar(index, self.rt.cur_size) {
            return v;
        }
        match index {
            8 => Value::float(&self.pos),
            10 => Value::f1(self.number),
            11 => Value::f1(self.depth.exp2()),
            12 => Value::f1(self.depth),
            _ => Value::f1(0.0),
        }
    }
    fn sample(&mut self, input: usize, pos: [f32; 2], color: bool, nearest: bool) -> [f32; 4] {
        // an FX-Map function sampling a pattern input (officeceilingsubstance001 node 401): as in a
        // pixel processor, nearest unless the filter operand is 1, tiling on both axes
        let Some(chain) = self.inputs.get(input) else { return [0.0; 4] };
        let img = match chain.as_ref() {
            InputChain::Host(v) => match v.first() {
                Some(im) => im.as_ref(),
                None => return [0.0; 4],
            },
        };
        // functions run on the CPU: exact float bilinear weights, not the texture unit's
        // (scratch/fb/fxsamp.py: 18/18 bit-exact; 1/256 weights up to 6e-4, UNORM integers 2e-3).
        // filter operand bit 1: edges clamped (see vm.rs op 51/52)
        let wr = self.filter & 2 == 0;
        let s = if nearest {
            img.nearest(pos[0], pos[1], (wr, wr))
        } else {
            img.bilinear_exact(pos[0], pos[1], (wr, wr))
        };
        if color || !img.color {
            s
        } else {
            let l = (s[0] + s[1] + s[2]) / 3.0;
            [l, l, l, 1.0]
        }
    }
    fn vp_value(&self, node: usize) -> Value {
        self.rt.vp_slot(node)
    }
    fn sample_filter(&mut self, filter: u16) {
        self.filter = filter;
    }
    fn var_access(&mut self, slot: u16, write: bool) {
        if let Some(t) = self.track {
            t.borrow_mut().access(slot, write);
        }
    }
    fn rand(&mut self) -> f32 {
        self.state = (self.lcg.0.wrapping_mul(self.state).wrapping_add(self.lcg.1)) & M24;
        if self.full_rand { self.state as f32 / 16777216.0 } else { (self.state >> 1) as f32 / 8388608.0 }
    }
    fn cpu_trig(&self) -> bool {
        true
    }
}

/// A pattern's footprint in f64: rotation and half sizes.
struct Cover {
    ca: f64,
    sa: f64,
    hx: f64,
    hy: f64,
    /// half extents of the screen-space bounding box
    ex: f64,
    ey: f64,
}

impl Cover {
    fn new(rot: f32, sz: [f32; 2]) -> Cover {
        let a = -(rot as f64) * std::f64::consts::TAU;
        let (ca, sa) = (a.cos(), a.sin());
        let (hx, hy) = (sz[0] as f64 / 2.0, sz[1] as f64 / 2.0);
        Cover { ca, sa, hx, hy, ex: (ca * hx).abs() + (sa * hy).abs(), ey: (sa * hx).abs() + (ca * hy).abs() }
    }
}

fn pattern(kind: u32, u: f32, v: f32, suppl: f32, gauss_edge: f32) -> f32 {
    let r2 = u * u + v * v;
    match kind {
        0 => 1.0,                                    // square
        1 => (r2 <= 1.0) as i32 as f32,              // disc
        2 => (1.0 - r2).max(0.0),                    // paraboloid
        3 => (1.0 - r2).max(0.0).powi(4),            // bell
        // gaussian: e^(−11.1 r²) shifted to reach 0 at r = 1 (cx/patterns/out/fresh base32, max 3.4e-7)
        4 => (crate::expf::expf(-11.1 * r2) - gauss_edge).max(0.0),
        5 => (1.0 - r2.sqrt()).max(0.0).powi(4),     // thorn
        6 => 1.0 - u.abs().max(v.abs()),             // pyramid
        7 => {
            // brick: patternsuppl = bevel width; smoothstep of the distance to each edge, both axes
            // multiplied (lab/py/brickprobe.py)
            if suppl <= 0.0 {
                1.0
            } else {
                let sm = |d: f32| {
                    let t = (d / suppl).clamp(0.0, 1.0);
                    t * t * (3.0 - 2.0 * t)
                };
                sm(1.0 - u.abs()) * sm(1.0 - v.abs())
            }
        }
        8 => {
            // Gradation fades out linearly for a positive supplement; negative
            // supplements are ignored (fresh 32f supplement sweep).
            (u + 1.0) * 0.5 * (1.0 - suppl.max(0.0))
        }
        9 => {
            // Waves: three lobes at zero, with twelve additional lobes per
            // positive supplement.  Its carrier is *not* hardware cos: it is
            // the folded quartic used by the generated-pattern evaluator.
            // Let x measure a quarter-wave (0 at an extremum, 1 at a zero).
            // The measured coefficient is 1.223936 (cos_path_probe.py).
            let waves = 3.0 + 12.0 * suppl.max(0.0);
            let cycle = (0.5 * waves * u).rem_euclid(1.0);
            let half = cycle.min(1.0 - cycle);
            let x = 4.0 * half.min(0.5 - half);
            let a = 1.223_936_f32;
            let wave = 1.0 - a * x * x + (a - 1.0) * x * x * x * x;
            let carrier = if half < 0.25 { wave } else { -wave };
            (1.0 - r2).max(0.0) * (carrier + 1.0) * 0.5
        }
        10 => {
            // The half-bell is a bell multiplied by a supplement-controlled
            // smooth transition across x.  At s=0 this is a sharp left half;
            // above one the transition folds around from the left.
            let d = 1.0 - suppl.max(0.0);
            let smooth = |x: f32| {
                let x = x.clamp(0.0, 1.0);
                x * x * (3.0 - 2.0 * x)
            };
            let factor = if d > 0.0 {
                1.0 - smooth(u / d)
            } else if d < 0.0 {
                smooth((u - d) / -d)
            } else {
                (u <= 0.0) as i32 as f32
            };
            (1.0 - r2).max(0.0).powi(4) * factor
        }
        11 => {
            // Ridged bell: a bell with an independent squared horizontal
            // taper.  Its supplement slot has no effect.
            (1.0 - r2).max(0.0).powi(4) * (1.0 - u.abs()).powi(2)
        }
        12 => {
            // Crescent.  s<=0 is the default left-to-right smooth mask.  At
            // s=1 the denominator is singular and Adobe returns zero; past it
            // the (negative) smoothstep argument clamps to zero, revealing the
            // unmasked radial base.
            let d = 1.0 - suppl.max(0.0);
            let smooth = |x: f32| {
                let x = x.clamp(0.0, 1.0);
                x * x * (3.0 - 2.0 * x)
            };
            let factor = if d == 0.0 { 0.0 } else { 1.0 - smooth((u + 1.0) / (2.0 * d)) };
            6.75 * r2 * (1.0 - r2).max(0.0).powi(2) * factor
        }
        13 => {
            // Capsule: a quadratic distance field.  Positive supplement
            // lengthens its flat middle by 0.77*s; negative values are ignored.
            let a = (u.abs() - 0.77 * suppl.max(0.0)).max(0.0);
            (1.0 - 20.0 * (a * a + v * v)).max(0.0)
        }
        14 => (1.0 - r2.sqrt()).max(0.0),            // cone
        15 => (u + 1.0) * 0.5 + suppl,               // gradation offset (unclamped)
        _ => (1.0 - r2).max(0.0).powi(4),
    }
}

#[allow(clippy::type_complexity)]
/// A recorded draw: src, index, image flags, centre, size, rotation, suppl, opacity, max blend,
/// weight.
type DrawRec = (u32, u32, u32, [f32; 2], [f32; 2], f32, f32, V4, bool, f32);

/// The parallel traversal's record: a draw, or a subtree (node offset, state, the index of the
/// variables at that point of the walk in `Ctx::snaps`) evaluated apart.
enum Item {
    D(DrawRec),
    T(usize, State, u32),
}

struct Ctx<'a> {
    deferred: Option<Vec<DrawRec>>,
    /// Parallel traversal (see `render`): draws and subtrees past `split_at` node calls are
    /// recorded here instead of drawn / entered.
    collect: Option<Vec<Item>>,
    /// distinct variable states at the recorded subtrees (consecutive equal ones shared)
    snaps: Vec<Vec<(u16, Value)>>,
    /// speculative workers: a shared stop flag and this worker's work in the current window (node
    /// calls). A task that reads a value an earlier task would have set can run away (a count read
    /// from a variable: metalplatessubstance002 node 31, > 20 GB) before the check after it —
    /// past the budget everything stops and the node runs sequentially.
    spec: Option<std::sync::Arc<std::sync::atomic::AtomicBool>>,
    work: u64,
    /// tree nodes visited by this context (runaway guard)
    visits: u64,
    /// variable entries the snapshots may still hold; exhausted = the walk stops, sequential
    /// (metalplatessubstance002: a counter changed at every copy → one full snapshot per task, > 20 GB)
    snap_budget: usize,
    /// variable accesses: the top walk's after its first subtree, or a worker's per subtree
    track: Option<std::cell::RefCell<VarTrack>>,
    call_depth: u32,
    split_at: u32,
    rt: &'a Runtime<'a>,
    p: &'a Program,
    out: Image,
    target_size: (usize, usize),
    color: bool,
    /// 8-bit color targets quantize the premultiplied fragment before blending, and the target
    /// after each layer. Higher precision formats use a different accumulation path.
    quantized_color: bool,
    quantized_gray: bool,
    max_depth: u32,
    hurst: f32,
    /// The global opacity (opacitymult): scales every quadrant's opacity (lab/py/opmultprobe.py).
    opmult: f32,
    /// Render and tiling ROIs (x0, x1, y0, y1) in FX-Map space, when the node has a render ROI.
    roi: Option<([f32; 4], [f32; 4])>,
    wrap: (bool, bool),
    /// Pattern inputs as mip chains (level 0 = the image, or metadata on the GPU path).
    inputs: std::sync::Arc<Vec<std::sync::Arc<InputChain>>>,
    input_formats: Vec<u32>,
    funcs: std::cell::RefCell<FxMap<usize, std::sync::Arc<Func>>>,
    /// weight(depth) for depths 0..64
    weights: Vec<f32>,
    /// The VM's memo buffers, reused by every evaluation of this render.
    bufs: std::cell::RefCell<crate::vm::EvalBufs>,
    /// Function variables shared by every evaluation of one render (set in one, read in later ones).
    vars: std::cell::RefCell<Vec<(u16, Value)>>,
    unsupported: Vec<String>,
}

/// A parameter value of up to 4 floats (no allocation per quadrant); derefs to its slice.
#[derive(Clone, Copy)]
struct V4 {
    n: u8,
    a: [f32; 4],
}

impl V4 {
    fn of(v: &[f32]) -> V4 {
        let mut a = [0.0; 4];
        let n = v.len().min(4);
        a[..n].copy_from_slice(&v[..n]);
        V4 { n: n as u8, a }
    }
}

impl std::ops::Deref for V4 {
    type Target = [f32];
    fn deref(&self) -> &[f32] {
        &self.a[..self.n as usize]
    }
}

impl std::fmt::Debug for V4 {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        (**self).fmt(f)
    }
}

/// FxHash (rustc's): the function cache is looked up once per evaluation; SipHash cost ~9%.
#[derive(Default)]
struct FxHasher(u64);

impl std::hash::Hasher for FxHasher {
    fn finish(&self) -> u64 {
        self.0
    }
    fn write(&mut self, bytes: &[u8]) {
        for &b in bytes {
            self.write_u64(b as u64);
        }
    }
    fn write_u64(&mut self, x: u64) {
        self.0 = (self.0.rotate_left(5) ^ x).wrapping_mul(0x51_7c_c1_b7_27_22_0a_95);
    }
    fn write_usize(&mut self, x: usize) {
        self.write_u64(x as u64);
    }
}

type FxMap<K, V> = std::collections::HashMap<K, V, std::hash::BuildHasherDefault<FxHasher>>;

#[derive(Clone, Copy)]
struct State {
    depth: u32,
    center: [f32; 2],
    seed: u32,
    branch: [f32; 2],
    number: f32,
}

impl<'a> Ctx<'a> {
    fn eval_with(&self, off: usize, st: &State, lcg: (u32, u32)) -> Value {
        self.eval_mode(off, st, lcg, false)
    }

    fn eval_mode(&self, off: usize, st: &State, lcg: (u32, u32), full_rand: bool) -> Value {
        let f = self.funcs.borrow_mut().entry(off).or_insert_with(|| {
            std::sync::Arc::new(Func::decode(self.p, off))
        }).clone();
        let mut env = QuadEnv { rt: self.rt, inputs: &self.inputs, state: st.seed & M24, number: st.number, depth: st.depth as f32, pos: st.center, lcg, full_rand, filter: 0, track: self.track.as_ref() };
        Eval::run_with_vars_in(&f, &mut env, &mut self.vars.borrow_mut(), &mut self.bufs.borrow_mut())
    }

    /// A 2-bit slot inside a parameter block: (value, next offset).
    /// A seed slot: the constant word, or a function's integer result (a float result is
    /// truncated), and the next offset.
    fn seed_slot(&self, at: usize, bits: u32, st: &State) -> (u32, usize) {
        match bits & 3 {
            1 => (self.p.w(at), at + 4),
            2 => {
                let v = self.eval_mode(self.p.w(at) as usize, st, SEED_SLOT_LCG, true);
                // an integer result becomes the seed as the bit pattern of its float value
                // (scratch/fb/varprobe.py on challenge_rooftop node 0: var0 = 125089088 computed by
                // a cast, and var0 = 0, 1, 5, 12345, 40000, 65541, 16777223, 77777777 from aligned
                // constants — all exact). Float results: unmeasured.
                let k = match v {
                    Value::I(_, x) => (x[0] as f32).to_bits(),
                    _ => v.as_f() as i64 as u32,
                };
                (k, at + 4)
            }
            _ => (0, at),
        }
    }

    #[allow(dead_code)]
    fn slot(&self, at: usize, bits: u32, n: usize, st: &State) -> (Option<V4>, usize) {
        self.slot_with(at, bits, n, st, (QUAD_A, QUAD_C))
    }

    fn slot_with(&self, at: usize, bits: u32, n: usize, st: &State, lcg: (u32, u32)) -> (Option<V4>, usize) {
        match bits & 3 {
            1 => {
                let mut a = [0.0; 4];
                for k in 0..n.min(4) {
                    a[k] = self.p.f(at + 4 * k);
                }
                (Some(V4 { n: n.min(4) as u8, a }), at + 4 * n)
            }
            2 => {
                let v = self.eval_with(self.p.w(at) as usize, st, lcg);
                (Some(V4::of(&v.fv()[..v.n().max(1)])), at + 4)
            }
            _ => (None, at),
        }
    }

    fn weight(&self, depth: u32) -> f32 {
        // per-depth table (the same expressions, computed once per render)
        if let Some(&w) = self.weights.get(depth as usize) {
            return w;
        }
        self.weight_calc(depth)
    }

    /// A context for evaluating subtrees apart: same node, own function cache, buffers and
    /// variables (a copy), draws recorded.
    fn worker(&self) -> Ctx<'a> {
        Ctx {
            deferred: Some(vec![]),
            collect: None,
            snaps: vec![],
            snap_budget: 0,
            spec: None,
            work: 0,
            visits: 0,
            track: Some(Default::default()),
            call_depth: 0,
            split_at: u32::MAX,
            rt: self.rt,
            p: self.p,
            out: Image::new(1, 1, self.color, [0.0; 4]),
            target_size: self.target_size,
            color: self.color,
            quantized_color: self.quantized_color,
            quantized_gray: self.quantized_gray,
            max_depth: self.max_depth,
            hurst: self.hurst,
            opmult: self.opmult,
            roi: self.roi,
            wrap: self.wrap,
            inputs: self.inputs.clone(),
            input_formats: self.input_formats.clone(),
            funcs: Default::default(),
            weights: self.weights.clone(),
            bufs: Default::default(),
            vars: std::cell::RefCell::new(self.vars.borrow().clone()),
            unsupported: vec![],
        }
    }

    fn weight_calc(&self, depth: u32) -> f32 {
        let h = self.hurst;
        if h == 0.0 {
            return 1.0;
        }
        let sum: f32 = (0..=self.max_depth).map(|k| h.powi(k as i32)).sum();
        h.powi(depth as i32) / sum
    }

    fn node(&mut self, off: usize, st: State) {
        if st.depth >= 64 || self.call_depth >= 64 {
            return;
        }
        // a runaway (malformed) tree fails the render; real trees stay far below this
        // (castle_wall 805: 17M stamps)
        self.visits += 1;
        if self.visits > 1 << 28 {
            panic!("FX-Map: more than 2^28 tree nodes visited (malformed program?)");
        }
        if self.collect.is_some() && self.snap_budget == 0 {
            return;
        }
        if let Some(a) = &self.spec {
            if a.load(std::sync::atomic::Ordering::Relaxed) {
                return;
            }
            let draws = self.deferred.as_ref().map_or(0, |d| d.len());
            self.work += 1;
            if self.work > 50_000_000 || draws > 20_000_000 {
                a.store(true, std::sync::atomic::Ordering::Relaxed);
                return;
            }
        }
        if let Some(c) = self.collect.as_mut() {
            if self.call_depth >= self.split_at {
                let first = self.snaps.is_empty();
                if self.snaps.last().is_none_or(|v| *v != *self.vars.borrow()) {
                    let n = self.vars.borrow().len().max(1);
                    if n > self.snap_budget {
                        self.snap_budget = 0;
                        return;
                    }
                    self.snap_budget -= n;
                    self.snaps.push(self.vars.borrow().clone());
                }
                c.push(Item::T(off, st, (self.snaps.len() - 1) as u32));
                if first {
                    // from here on, every variable the top walk touches counts
                    self.track = Some(Default::default());
                }
                return;
            }
        }
        self.call_depth += 1;
        self.node_body(off, st);
        self.call_depth -= 1;
    }

    fn node_body(&mut self, off: usize, st: State) {
        let p = self.p;
        let w = p.w(off);
        let kind = w & 7;
        let mut o = off + 4;
        match kind {
            0 => self.quadrant(off, w, st),
            1 | 3 => {
                let mut st = st;
                if (w >> 4) & 3 != 0 {
                    let (k, n) = self.seed_slot(o, (w >> 4) & 3, &st);
                    // a seed slot replaces the seed, or with the inherit bit is added to the
                    // parent's (lab/py/seedslot.py)
                    st.seed = if (w >> 3) & 1 == 0 { k } else { st.seed.wrapping_add(k) } & M24;
                    o = n;
                }
                if kind == 1 {
                    let mut value = (w >> 6) & 1;
                    if w & 0x80 != 0 {
                        let fst = st;
                        value = self.eval_with(p.w(o) as usize, &fst, SWITCH_LCG).as_bool() as u32;
                        o += 4;
                    }
                    let child = p.w(o + 4 * value as usize) as usize;
                    if child != 0 {
                        self.node(child, st);
                    }
                } else {
                    // the count fills the 24 bits above bit 8 (cartoon_slab node 1745: 250,000 = 500 × 500)
                    let mut count = w >> 8;
                    
                    if w & 0x80 != 0 {
                        // the count function draws from its own stream: ITER_COUNT applied to the
                        // Iterate's seed (lab/py/itercount*.py)
                        let fst = st;
                        count = self.eval_with(p.w(o) as usize, &fst, ITER_COUNT_LCG).as_f().max(0.0) as u32;
                        // a speculative task with a large count that may come from a variable an
                        // earlier task sets: stop speculating (see `spec`)
                        if count > 65_536 {
                            if let (Some(a), Some(t)) = (&self.spec, &self.track) {
                                if !t.borrow().read_ext.is_empty() {
                                    a.store(true, std::sync::atomic::Ordering::Relaxed);
                                    return;
                                }
                            }
                        }
                        o += 4;
                    }
                    let c1 = p.w(o) as usize;
                    // output0 (when connected) runs once with the Iterate's own seed, before output1 (iterorder.py)
                    if w & 0x40 != 0 {
                        let c0 = p.w(o + 4) as usize;
                        if c0 != 0 {
                            self.node(c0, st);
                        }
                    }
                    let mut s = st.seed;
                    {
                    for j in 0..count {
                        s = (ITER.0.wrapping_mul(s).wrapping_add(ITER.1)) & M24;
                        if c1 != 0 {
                            let number = j as f32;
                            self.node(c1, State { seed: s, number, ..st });
                        }
                    }
                    }
                }
            }
            _ => self.unsupported.push(format!("fx-map node kind {kind}")),
        }
    }

    fn quadrant(&mut self, off: usize, w: u32, st: State) {
        let p = self.p;
        let mut o = off + 4;
        let src = (w >> 6) & 3;
        let image_flags = if w & 0x8000_0000 != 0 {
            o += 4;
            p.w(off + 4)
        } else {
            0
        };
        let has_params = (w & 0x30) != 0 || [19, 21, 23, 25, 27, 29].iter().any(|b| (w >> b) & 3 != 0) || image_flags & 2 != 0;
        let mut st = st;
        let mut vals: [Option<V4>; 7] = [None; 7];
        if has_params {
            let mut at = p.w(o) as usize;
            o += 4;
            let (k, n) = self.seed_slot(at, (w >> 4) & 3, &st);
            at = n;
            // a seed slot (absent: 0) replaces the seed, or with the inherit bit is added to the
            // parent's (lab/py/seedslot.py)
            st.seed = if (w >> 3) & 1 == 0 { k } else { st.seed.wrapping_add(k) } & M24;
            let nc = if self.color { 4 } else { 1 };
            for (k, (bit, n)) in [(19, nc), (21, 2), (23, 2), (25, 2), (27, 1), (29, 1)].into_iter().enumerate() {
                // each parameter function draws from its own LCG (SLOT_LCG)
                let (v, next) = self.slot_with(at, w >> bit, n, &st, SLOT_LCG[k]);
                vals[k] = v;
                at = next;
            }
            if image_flags & 2 != 0 {
                vals[6] = self.slot_with(at, 2, 1, &st, IMAGE_INDEX_LCG).0;
            }
        }
        let [opacity, branch, frame, size, rot, suppl, imgidx] = vals;
        let mut st2 = st;
        if let Some(b) = &branch {
            // the branch offset joins the quadtree centre at once (children start from centre +
            // offset, then add their quadrant offsets): the f32 summation order decides disc-edge
            // ties of far-offset stamps (concrete_smooth 23, "the 0.1545 family": 2 pixels → 0).
            st2.branch = st.branch;
            st2.center = [st.center[0] + b[0], st.center[1] + b[1]];
        }
        if src != 0 {
            let s = 1.0 / (1u32 << st.depth) as f32;
            let fr = frame.unwrap_or(V4 { n: 2, a: [0.0; 4] });
            let c = [st2.center[0] + st2.branch[0] + fr[0], st2.center[1] + st2.branch[1] + fr[1]];
            let sz = size.map_or([s, s], |v| [v[0] * s, v.get(1).copied().unwrap_or(v[0]) * s]);
            let op = opacity.unwrap_or(V4 { n: 4, a: [1.0; 4] });
            let blend_max = (w >> 18) & 1 == 1;
            let index = if src == 2 { imgidx.map_or((w >> 8) & 0xF, |v| v[0] as u32) } else { (w >> 8) & 0xF };
            let (rv, sv, wt) = (rot.map_or(0.0, |v| v[0]), suppl.map_or(0.0, |v| v[0]), self.weight(st.depth) * self.opmult);
            if let Some(cl) = self.collect.as_mut() {
                cl.push(Item::D((src, index, image_flags, c, sz, rv, sv, op, blend_max, wt)));
            } else if let Some(d) = self.deferred.as_mut() {
                // draws replayed at the end in their groups (see render)
                d.push((src, index, image_flags, c, sz, rv, sv, op, blend_max, wt));
            } else {
                self.draw(src, index, image_flags, c, sz, rv, sv, &op, blend_max, wt);
            }
        }
        let depth = st.depth + 1;
        if depth >= 64 {
            return;
        }
        let (m, i) = CHILD[(depth as usize - 1).min(CHILD.len() - 1)];
        let q = 1.0 / (1u32 << depth) as f32 / 2.0;
        let mut kids = [0usize; 4];
        if w & 0x10000 != 0 {
            for k in 0..4 {
                kids[k] = p.w(o + 4 * k) as usize;
            }
        } else if w & 0x20000 != 0 {
            kids = [p.w(o) as usize; 4];
        } else {
            return;
        }
        let mut cs = st.seed;
        for (k, &child) in kids.iter().enumerate() {
            cs = (m.wrapping_mul(cs).wrapping_add(i)) & M24;
            if child == 0 {
                continue;
            }
            let dx = if k % 2 == 0 { -q } else { q };
            let dy = if k < 2 { -q } else { q };
            self.node(child, State { depth, center: [st2.center[0] + dx, st2.center[1] + dy], seed: cs, branch: st2.branch, number: st.number });
        }
    }

    #[allow(clippy::too_many_arguments)]
    fn draw(&mut self, src: u32, index: u32, image_flags: u32, c: [f32; 2], sz: [f32; 2], rot: f32, suppl: f32, op: &[f32], blend_max: bool, weight: f32) {
        if !c[0].is_finite() || !c[1].is_finite() || !sz[0].is_finite() || !sz[1].is_finite() || sz[0] == 0.0 || sz[1] == 0.0 || !rot.is_finite() {
            return;
        }
        let (w, h) = (self.out.w, self.out.h);
        // early out: a stamp whose bounding extent holds no pixel centre on an axis covers nothing
        // (the coverage test needs |d| ≤ the box half-extent ≤ ext); most stamps of deep FX-Maps are
        // sub-pixel (led_stripe 8997: 1.39M draws, 24.6k pixels). Not for mip-mapped images
        if !(src == 2 && ((image_flags >> 2) & 3) != 1) {
            let ext = (sz[0].abs().max(sz[1].abs())) as f64 * 0.7072;
            if let Some((r, t)) = self.roi {
                // FX-Map space: pixel centre px at r0 + (px + ½)/w·rw; any tiling copy counts
                let (rw, rh) = ((r[1] - r[0]) as f64, (r[3] - r[2]) as f64);
                let (tw, th) = ((t[1] - t[0]) as f64, (t[3] - t[2]) as f64);
                let ext32 = (sz[0].abs().max(sz[1].abs())) * 0.7072;
                // tiling copies k0..=k1 (offset k·period), or just the stamp itself
                let copies = |cc: f32, lo: f32, period: f32, wrap: bool| -> (i64, i64, f64) {
                    if !wrap || period <= 0.0 { return (0, 0, 0.0); }
                    let k0 = ((lo - (cc + ext32)) / period).floor() as i64;
                    let k1 = ((lo + period - (cc - ext32)) / period).ceil() as i64;
                    (k0, k1, period as f64)
                };
                let any = |cc: f64, r0: f64, span: f64, n: usize| {
                    if span == 0.0 { return true; }
                    let (a, b) = ((cc - ext - r0) / span * n as f64 - 0.5, (cc + ext - r0) / span * n as f64 - 0.5);
                    let (lo, hi) = (a.min(b).ceil().max(0.0), a.max(b).floor().min(n as f64 - 1.0));
                    lo <= hi
                };
                let xs = copies(c[0], t[0], tw as f32, self.wrap.0);
                let ys = copies(c[1], t[2], th as f32, self.wrap.1);
                let hit_x = (xs.0..=xs.1).any(|k| any(c[0] as f64 + k as f64 * xs.2, r[0] as f64, rw, w));
                let hit_y = (ys.0..=ys.1).any(|k| any(c[1] as f64 + k as f64 * ys.2, r[2] as f64, rh, h));
                if !(hit_x && hit_y) {
                    return;
                }
            } else {
                let none = |cc: f32, n: usize| {
                    let (lo, hi) = ((cc as f64 - ext) * n as f64 - 0.5, (cc as f64 + ext) * n as f64 - 0.5);
                    lo.ceil() > hi.floor()
                };
                if none(c[0], w) || none(c[1], h) {
                    return;
                }
            }
        }
        let a = -rot * std::f32::consts::TAU;
        let (ca, sa) = sample_rotation(rot, src == 2 && (image_flags >> 2) & 3 == 2);
        // coverage is decided in double precision: a 45° square whose edges pass through pixel centres
        // in f32 matches sbsrender only so (scratch/rast/emu.py: f64 geometry, 0 of 25 cases differ)
        let cov = Cover::new(rot, sz);
        if cov.ex == 0.0 || cov.ey == 0.0 {
            return;
        }
        let ex = cov.ex as f32;
        let ey = cov.ey as f32;
        // an image index past the last pattern input takes the last one (negative: the first;
        // scratch/fb/idxprobe.py: indices 2..5 of two inputs draw input 1); none connected: nothing
        if src == 2 && self.inputs.is_empty() {
            return;
        }
        let index = if src == 2 { index.min(self.inputs.len() as u32 - 1) } else { index };
        let op_a = op.get(3).copied().unwrap_or(1.0);
        if self.color && (op_a.is_nan() || op[..3.min(op.len())].iter().any(|x| x.is_nan())) {
            return;
        }
        // image patterns: filtering from the image flags (bits 2-3: 0 bilinear + mips, 1 bilinear,
        // 2 nearest); the mip level is the nearest to the LOD, log2 of the longer texel derivative
        // per pixel step, its length as the reference GPU computes it (`hw_len`; rotated stamps
        // switch level up to ±0.08 LOD away from the Euclidean value; scratch/fb/mipbisect.py).
        // Measured exactly for square stamps at all angles and for 1.5:1 stamps up to 20° from an
        // axis; 1.5:1 stamps near 45° take a longer length than this (see NOTES 2026-10-30).
        let filter = (image_flags >> 2) & 3;
        let scale = self.roi.map_or(1.0, |(r, _)| (r[1] - r[0]).abs().max((r[3] - r[2]).abs()));
        let level = if src == 2 && (filter == 0) {
            let (iw, ih) = self.inputs[index as usize].level_size(0);
            let tx = iw as f32 / (sz[0].abs() / scale * w as f32);
            let ty = ih as f32 / (sz[1].abs() / scale * h as f32);
            let texels = {
                // texel derivatives along the screen x and y axes; near 45° non-square stamps move
                // toward the length of the larger texel scale's row (see `ROW_BLEND`)
                let (c, s) = (a.cos().abs(), a.sin().abs());
                let cols = hw_len(c * tx, s * ty).max(hw_len(s * tx, c * ty));
                let t = tx.max(ty);
                let rows = hw_len(c * t, s * t);
                cols + row_blend(c.min(s).atan2(c.max(s))) * (rows - cols)
            };
            texels.log2().round().max(0.0) as usize
        } else {
            0
        };
        let (img_ref, in_fmt, gray_from_color) = if src == 2 {
            let chain = self.inputs[index as usize].host();
            let im = chain[level.min(chain.len() - 1)].as_ref();
            (Some(im), self.input_formats[index as usize], self.inputs[index as usize].color())
        } else {
            (None, 0, false)
        };
        let gauss_edge = if src == 1 && index == 4 { crate::expf::expf(-11.1) } else { 0.0 };
        let sample = Sample {
            src,
            index,
            filter,
            suppl,
            gauss_edge,
            blend_max,
            weight,
            op_a,
            color: self.color,
            quantized_color: self.quantized_color,
            quantized_gray: self.quantized_gray,
            in_fmt,
            gray_from_color,
            img: img_ref,
        };
        let half_sz0 = sz[0] / 2.0;
        let half_sz1 = sz[1] / 2.0;
        let w_pow2 = w.is_power_of_two();
        let h_pow2 = h.is_power_of_two();
        let w_mask = w.wrapping_sub(1);
        let h_mask = h.wrapping_sub(1);
        const T: f64 = 1e-6;

        struct SyncPx(*mut [f32; 4]);
        // SAFETY: row-parallel stamp passes assign each `py` to a distinct `row_y` (`rows <= h`),
        // so threads write strictly disjoint rows of `out.px`.
        unsafe impl Sync for SyncPx {}

        if let Some((r, t)) = self.roi {
            // FX-Map space → image: the render ROI (x0, x1, y0, y1) fills the image; patterns wrap
            // inside the tiling ROI only (copies a tiling period apart), nothing is drawn outside
            // it on a tiled axis (lab/py/roiprobe.py)
            let (rw, rh) = (r[1] - r[0], r[3] - r[2]);
            let (tw, th) = (t[1] - t[0], t[3] - t[2]);
            let copies = |cc: f32, lo: f32, period: f32, wrap: bool, e_axis: f32| -> Vec<f32> {
                if !wrap || period <= 0.0 {
                    return vec![0.0];
                }
                let k0 = ((lo - (cc + e_axis)) / period).floor() as i64;
                let k1 = ((lo + period - (cc - e_axis)) / period).ceil() as i64;
                (k0..=k1).map(|k| k as f32 * period).collect()
            };
            let wrap = self.wrap;
            for oy in copies(c[1], t[2], th, wrap.1, ey) {
                for ox in copies(c[0], t[0], tw, wrap.0, ex) {
                    let (cx, cy) = (c[0] + ox, c[1] + oy);
                    let px0 = ((((cx - ex) - r[0]) / rw * w as f32).floor() as i64 - 1).max(0);
                    let px1 = ((((cx + ex) - r[0]) / rw * w as f32).ceil() as i64 + 1).min(w as i64 - 1);
                    let py0 = ((((cy - ey) - r[2]) / rh * h as f32).floor() as i64 - 1).max(0);
                    let py1 = ((((cy + ey) - r[2]) / rh * h as f32).ceil() as i64 + 1).min(h as i64 - 1);
                    if px0 > px1 || py0 > py1 {
                        continue;
                    }
                    let rows = (py1 - py0 + 1) as usize;
                    let cols = (px1 - px0 + 1) as usize;
                    let run_row = |dst_row: &mut [[f32; 4]], py: i64| {
                        let fy = r[2] + (py as f32 + 0.5) / h as f32 * rh;
                        if wrap.1 && (fy < t[2] || fy >= t[3]) {
                            return;
                        }
                        let fy64 = r[2] as f64 + (py as f64 + 0.5) / h as f64 * rh as f64;
                        let dy64 = fy64 - cy as f64;
                        let by = dy64 / cov.ey;
                        if !(by > -1.0 + T && by <= 1.0 + T) {
                            return;
                        }
                        let sa_dy64 = cov.sa * dy64;
                        let ca_dy64 = cov.ca * dy64;
                        let dy = fy - cy;
                        let sa_dy = sa * dy;
                        let ca_dy = ca * dy;
                        for px in px0..=px1 {
                            let fx = r[0] + (px as f32 + 0.5) / w as f32 * rw;
                            if wrap.0 && (fx < t[0] || fx >= t[1]) {
                                continue;
                            }
                            let fx64 = r[0] as f64 + (px as f64 + 0.5) / w as f64 * rw as f64;
                            let dx64 = fx64 - cx as f64;
                            if outside64_row(&cov, dx64, sa_dy64, ca_dy64) {
                                continue;
                            }
                            let dx = fx - cx;
                            let lx = (ca * dx - sa_dy) / half_sz0;
                            let ly = (sa * dx + ca_dy) / half_sz1;
                            splat_pixel(&mut dst_row[px as usize], lx, ly, &sample, op);
                        }
                    };
                    if rows >= 16 && rows.saturating_mul(cols) >= 65_536 {
                        use rayon::prelude::*;
                        let dst = SyncPx(self.out.px.as_mut_ptr());
                        let dst_ref = &dst;
                        (py0..=py1).into_par_iter().for_each(|py| {
                            // SAFETY: `0 <= py0 <= py <= py1 < h`, so each `py` accesses a distinct row.
                            let row = unsafe { std::slice::from_raw_parts_mut(dst_ref.0.add(py as usize * w), w) };
                            run_row(row, py);
                        });
                    } else {
                        for py in py0..=py1 {
                            let row_base = py as usize * w;
                            run_row(&mut self.out.px[row_base..row_base + w], py);
                        }
                    }
                }
            }
            return;
        }
        let mut x0 = ((c[0] - ex) * w as f32 - 1.0).floor() as i64;
        let mut x1 = ((c[0] + ex) * w as f32 + 1.0).ceil() as i64;
        let mut y0 = ((c[1] - ey) * h as f32 - 1.0).floor() as i64;
        let mut y1 = ((c[1] + ey) * h as f32 + 1.0).ceil() as i64;
        if !self.wrap.0 {
            x0 = x0.max(0);
            x1 = x1.min(w as i64 - 1);
        }
        if !self.wrap.1 {
            y0 = y0.max(0);
            y1 = y1.min(h as i64 - 1);
        }
        if x0 > x1 || y0 > y1 {
            return;
        }
        let rows = (y1 - y0 + 1) as usize;
        let cols = (x1 - x0 + 1) as usize;
        let run_row = |dst_row: &mut [[f32; 4]], py: i64| {
            let dy64 = (py as f64 + 0.5) / h as f64 - c[1] as f64;
            let by = dy64 / cov.ey;
            if !(by > -1.0 + T && by <= 1.0 + T) {
                return;
            }
            let sa_dy64 = cov.sa * dy64;
            let ca_dy64 = cov.ca * dy64;
            let dy = (py as f32 + 0.5) / h as f32 - c[1];
            let sa_dy = sa * dy;
            let ca_dy = ca * dy;
            for px in x0..=x1 {
                let dx64 = (px as f64 + 0.5) / w as f64 - c[0] as f64;
                if outside64_row(&cov, dx64, sa_dy64, ca_dy64) {
                    continue;
                }
                let dx = (px as f32 + 0.5) / w as f32 - c[0];
                let lx = (ca * dx - sa_dy) / half_sz0;
                let ly = (sa * dx + ca_dy) / half_sz1;
                let col_x = if w_pow2 { (px as usize) & w_mask } else { px.rem_euclid(w as i64) as usize };
                splat_pixel(&mut dst_row[col_x], lx, ly, &sample, op);
            }
        };
        if rows >= 16 && rows <= h && rows.saturating_mul(cols) >= 65_536 {
            use rayon::prelude::*;
            let dst = SyncPx(self.out.px.as_mut_ptr());
            let dst_ref = &dst;
            (y0..=y1).into_par_iter().for_each(|py| {
                let row_y = if h_pow2 { (py as usize) & h_mask } else { py.rem_euclid(h as i64) as usize };
                // SAFETY: `rows <= h`, so every `py in y0..=y1` maps to a unique `row_y < h`.
                let row = unsafe { std::slice::from_raw_parts_mut(dst_ref.0.add(row_y * w), w) };
                run_row(row, py);
            });
        } else {
            for py in y0..=y1 {
                let row_y = if h_pow2 { (py as usize) & h_mask } else { py.rem_euclid(h as i64) as usize };
                let row_base = row_y * w;
                run_row(&mut self.out.px[row_base..row_base + w], py);
            }
        }
    }
}

#[inline]
fn outside64_row(c: &Cover, dx: f64, sa_dy: f64, ca_dy: f64) -> bool {
    const T: f64 = 1e-6;
    let bx = dx / c.ex;
    if !(bx > -1.0 + T && bx <= 1.0 + T) {
        return true;
    }
    let lx = (c.ca * dx - sa_dy) / c.hx;
    let ly = (c.sa * dx + ca_dy) / c.hy;
    !(lx.abs() <= 1.0 + T && ly.abs() <= 1.0 + T)
}

/// One pattern sample (local coordinates lx, ly in [-1, 1]) blended into output pixel `dst`.
#[inline]
fn splat_pixel(dst: &mut [f32; 4], lx: f32, ly: f32, sm: &Sample<'_>, op: &[f32]) {
    let Sample { src, index, filter, suppl, gauss_edge, blend_max, weight, op_a, color, quantized_color, quantized_gray, in_fmt, gray_from_color, img } = *sm;
    // pattern sample s: generated patterns are (1, 1, 1, p) in color, p in gray;
    // images give RGBA. Measured (fxcolorfit.py).
    if color {
        let s = if src == 1 {
            let p = pattern(index, lx, ly, suppl, gauss_edge);
            [1.0, 1.0, 1.0, p]
        } else {
            let im = img.unwrap();
            let (u, v) = ((lx + 1.0) / 2.0, (ly + 1.0) / 2.0);
            if filter == 2 { im.nearest_border(u, v) } else { im.bilinear_border(u, v, in_fmt) }
        };
        let a = op_a * s[3] * weight;
        if a.is_nan() || s.iter().any(|x| x.is_nan()) {
            return;
        }
        if quantized_color {
            // Quantize the premultiplied fragment first, then the blended destination. The
            // latter uses ordinary nearest rounding, not image::unorm's fixed-point rule.
            let src = [op[0] * s[0] * a, op[1] * s[1] * a, op[2] * s[2] * a, a]
                .map(|v| crate::image::unorm(v, 8) as f32 / 255.0);
            for ch in 0..4 {
                let d = if blend_max || ch == 3 { dst[ch] * (1.0 - src[3]) } else { dst[ch] };
                dst[ch] = ((src[ch] + d).clamp(0.0, 1.0) * 255.0).round() / 255.0;
            }
            return;
        }
        if src == 1 && index == 15 && !blend_max {
            // gradation offset: the supplement is added after the opacity, to colour and alpha
            // (one additive layer over 0: rgb = op·op_a·(u+1)/2 + s, a = op_a·(u+1)/2 + s;
            // scratch/fb/gofsprobe.py); max blend / 8-bit colour: unmeasured
            let core = op_a * (s[3] - suppl) * weight;
            for ch in 0..3 {
                dst[ch] += op[ch] * core + suppl;
            }
            dst[3] += (core + suppl) * (1.0 - dst[3]);
            return;
        }
        for ch in 0..3 {
            let c = op[ch] * s[ch];
            dst[ch] = if blend_max { dst[ch] + (c - dst[ch]) * a } else { dst[ch] + c * a };
        }
        dst[3] += a * (1.0 - dst[3]);
    } else {
        // a gray FX-Map draws nothing from a color image (measured, lab/py/fxgrayimg.py)
        // Image-pattern gray values pass through a transparency complement before opacity.
        // Preserve the two f32 subtractions: replacing them with s[0] changes low bits.
        // Generated patterns/CPU function results do not take this path.
        let p = if src == 1 {
            pattern(index, lx, ly, suppl, gauss_edge)
        } else if gray_from_color {
            0.0
        } else {
            let im = img.unwrap();
            let (u, v) = ((lx + 1.0) / 2.0, (ly + 1.0) / 2.0);
            let s = if filter == 2 { im.nearest_border(u, v) } else { im.bilinear_border(u, v, in_fmt) };
            1.0 - (1.0 - s[0])
        };
        // gradation offset: the supplement is added after the opacity, op·(u+1)/2 + s
        // (feather_generator node 64: per-strip slope = opacity, offset = supplement)
        let val = if src == 1 && index == 15 { op[0] * (p - suppl) * weight + suppl } else { op[0] * p * weight };
        if val.is_nan() {
            return;
        }
        if quantized_gray {
            let source = crate::image::unorm(val, 8);
            let destination = (dst[0] * 255.0).round() as u32;
            let g = if blend_max { destination.max(source) } else { (destination + source).min(255) };
            *dst = Image::gray(g as f32 / 255.0);
            return;
        }
        let g = if blend_max { dst[0].max(val) } else { dst[0] + val };
        *dst = Image::gray(g);
    }
}

#[derive(Clone, Copy)]
struct Sample<'a> {
    src: u32,
    index: u32,
    filter: u32,
    suppl: f32,
    gauss_edge: f32,
    blend_max: bool,
    weight: f32,
    op_a: f32,
    color: bool,
    quantized_color: bool,
    quantized_gray: bool,
    in_fmt: u32,
    gray_from_color: bool,
    img: Option<&'a Image>,
}

fn max_depth(p: &Program, off: usize, d: u32, seen: &mut Vec<usize>) -> u32 {
    if seen.len() > 100_000 {
        return d;
    }
    seen.push(off);
    let w = p.w(off);
    let kind = w & 7;
    let mut o = off + 4;
    match kind {
        0 => {
            if w & 0x8000_0000 != 0 {
                o += 4;
            }
            let ifl = if w & 0x8000_0000 != 0 { p.w(off + 4) } else { 0 };
            if (w & 0x30) != 0 || [19, 21, 23, 25, 27, 29].iter().any(|b| (w >> b) & 3 != 0) || ifl & 2 != 0 {
                o += 4;
            }
            let kids: Vec<usize> = if w & 0x10000 != 0 {
                (0..4).map(|k| p.w(o + 4 * k) as usize).collect()
            } else if w & 0x20000 != 0 {
                vec![p.w(o) as usize]
            } else {
                vec![]
            };
            kids.into_iter().filter(|&k| k != 0).map(|k| max_depth(p, k, d + 1, seen)).max().unwrap_or(d)
        }
        1 | 3 => {
            if (w >> 4) & 3 != 0 {
                o += 4;
            }
            if w & 0x80 != 0 {
                o += 4;
            }
            let nk = if kind == 1 || w & 0x40 != 0 { 2 } else { 1 };
            (0..nk).map(|k| p.w(o + 4 * k) as usize).filter(|&k| k != 0).map(|k| max_depth(p, k, d, seen)).max().unwrap_or(d)
        }
        _ => d,
    }
}

fn scan_groups(p: &Program, off: usize, seen: &mut std::collections::HashSet<usize>, acc: &mut (std::collections::BTreeSet<u32>, bool, bool)) {
    if off == 0 || !seen.insert(off) || seen.len() > 100_000 {
        return;
    }
    let w = p.w(off);
    let kind = w & 7;
    let mut o = off + 4;
    match kind {
        0 => {
            let ifl = if w & 0x8000_0000 != 0 { o += 4; p.w(off + 4) } else { 0 };
            match (w >> 6) & 3 {
                1 => { acc.0.insert((w >> 8) & 0xF); }
                2 => { acc.1 = true; if ifl & 2 != 0 { acc.2 = true; } }
                _ => {}
            }
            if (w & 0x30) != 0 || [19, 21, 23, 25, 27, 29].iter().any(|b| (w >> b) & 3 != 0) || ifl & 2 != 0 {
                o += 4;
            }
            let kids: Vec<usize> = if w & 0x10000 != 0 {
                (0..4).map(|k| p.w(o + 4 * k) as usize).collect()
            } else if w & 0x20000 != 0 {
                vec![p.w(o) as usize]
            } else {
                vec![]
            };
            for k in kids { scan_groups(p, k, seen, acc); }
        }
        1 | 3 => {
            if (w >> 4) & 3 != 0 { o += 4; }
            if w & 0x80 != 0 { o += 4; }
            let nk = if kind == 1 || w & 0x40 != 0 { 2 } else { 1 };
            for k in 0..nk { scan_groups(p, p.w(o + 4 * k) as usize, seen, acc); }
        }
        _ => {}
    }
}

/// Evaluate the tree in parallel: the top is walked recording draws and subtrees (tasks, with the
/// variables at that point) in traversal order; the tasks run on rayon workers, each recording its
/// draws; the records are spliced back in order and drawn as a sequential traversal would (or
/// grouped, as usual). Each quadrant's random state comes from its parent's seed, so a subtree is
/// a function of its state and the variables it reads. Every task starts from the variables the
/// top walk had at its place; that is what a sequential run gives it unless it reads (before
/// writing it itself) a variable an earlier task wrote, or the top walk after the first task
/// touches one a task wrote — checked on the recorded accesses (a copy that sets and then gets its
/// own variables is fine). Otherwise the walk goes one level deeper (the setting moves into the
/// top walk), up to a limit, and then the caller traverses sequentially.
/// Returns false when nothing was done.
fn traverse_parallel(ctx: &mut Ctx, root_off: usize, root: State) -> bool {
    use rayon::prelude::*;
    use std::sync::atomic::{AtomicBool, Ordering};
    let threads = rayon::current_num_threads();
    if threads < 2 {
        return false;
    }
    let vars0 = ctx.vars.borrow().clone();
    let unsup0 = ctx.unsupported.len();
    let mut last_tasks = 0;
    let union = |a: &mut Vec<u16>, b: &[u16]| {
        for x in b {
            if !a.contains(x) {
                a.push(*x);
            }
        }
    };
    for split in 1..=8u32 {
        *ctx.vars.borrow_mut() = vars0.clone();
        ctx.unsupported.truncate(unsup0);
        ctx.collect = Some(vec![]);
        ctx.snaps.clear();
        ctx.snap_budget = 8 << 20;
        ctx.track = None;
        ctx.split_at = split;
        ctx.call_depth = 0;
        ctx.node(root_off, root);
        let mut items = ctx.collect.take().unwrap();
        ctx.split_at = u32::MAX;
        if ctx.snap_budget == 0 {
            // too many distinct variable states to keep: sequential
            ctx.snaps.clear();
            break;
        }
        let top = ctx.track.take().map(|t| t.into_inner()).unwrap_or_default();
        let snaps = std::mem::take(&mut ctx.snaps);
        let tasks: Vec<(usize, usize, State, u32)> = items.iter().enumerate().filter_map(|(i, it)| if let Item::T(o, s, v) = it { Some((i, *o, *s, *v)) } else { None }).collect();
        // too few tasks to share: one level deeper, while that still adds tasks
        if !tasks.is_empty() && tasks.len() < 4 * threads && split < 8 && (split < 3 || tasks.len() > last_tasks) {
            last_tasks = tasks.len();
            continue;
        }
        // the tasks in windows (memory: a window's draws, not the whole tree's — castle_wall 805
        // has 17M stamps): each window runs in parallel, is checked, then spliced and drawn in
        // traversal order. A failed check rolls everything back (the target image or the grouped
        // list) and the walk goes one level deeper.
        let backup = if ctx.deferred.is_none() { Some(ctx.out.clone()) } else { None };
        let def0 = ctx.deferred.as_ref().map(|d| d.len());
        let window = (threads * 64).max(1);
        let nworkers = (threads * 4).min(tasks.len()).max(1);
        let runaway = std::sync::Arc::new(AtomicBool::new(false));
        let mut workers: Vec<Ctx> = (0..nworkers).map(|_| { let mut w = ctx.worker(); w.spec = Some(runaway.clone()); w }).collect();
        let mut written: Vec<u16> = vec![];
        let mut ok = true;
        let mut next_item = 0usize;
        let mut items: Vec<Option<Item>> = items.drain(..).map(Some).collect();
        let splice = |ctx: &mut Ctx, recs: Vec<DrawRec>| {
            for (src, index, fl, c, sz, rv, sv, op, bm, wt) in recs {
                if let Some(d) = ctx.deferred.as_mut() {
                    d.push((src, index, fl, c, sz, rv, sv, op, bm, wt));
                } else {
                    ctx.draw(src, index, fl, c, sz, rv, sv, &op, bm, wt);
                }
            }
        };
        for win in tasks.chunks(window) {
            let per = win.len().div_ceil(nworkers).max(1);
            let chunks: Vec<&[(usize, usize, State, u32)]> = win.chunks(per).collect();
            let abort = AtomicBool::new(false);
            for w in workers.iter_mut() {
                w.work = 0;
            }
            // per chunk: the tasks' draws, the variables read from outside the chunk, written
            type ChunkOut = (Vec<(usize, Vec<DrawRec>)>, Vec<u16>, Vec<u16>, Vec<String>);
            let results: Vec<ChunkOut> = workers[..chunks.len()]
                .par_iter_mut()
                .zip(chunks.into_par_iter())
                .map(|(w, chunk)| {
                    let (mut out, mut ext, mut wrote) = (Vec::with_capacity(chunk.len()), vec![], vec![]);
                    for &(i, off, st, si) in chunk {
                        if abort.load(Ordering::Relaxed) {
                            break;
                        }
                        w.vars.borrow_mut().clone_from(&snaps[si as usize]);
                        *w.track.as_ref().unwrap().borrow_mut() = VarTrack::default();
                        w.node(off, st);
                        let t = w.track.as_ref().unwrap().borrow();
                        if t.read_ext.iter().any(|v| wrote.contains(v)) {
                            abort.store(true, Ordering::Relaxed);
                            break;
                        }
                        union(&mut ext, &t.read_ext);
                        union(&mut wrote, &t.written);
                        drop(t);
                        out.push((i, std::mem::take(w.deferred.as_mut().unwrap())));
                    }
                    (out, ext, wrote, std::mem::take(&mut w.unsupported))
                })
                .collect();
            if runaway.load(Ordering::Relaxed) {
                ok = false;
                break;
            }
            ok = !abort.load(Ordering::Relaxed);
            if ok {
                for (_, ext, wrote, _) in &results {
                    if ext.iter().any(|v| written.contains(v)) {
                        ok = false;
                        break;
                    }
                    union(&mut written, wrote);
                }
            }
            if ok && top.read_ext.iter().chain(&top.written).any(|v| written.contains(v)) {
                ok = false;
            }
            if !ok {
                break;
            }
            // splice: the items up to this window's last task, in order
            let last = win.last().unwrap().0;
            let mut sub: Vec<(usize, Vec<DrawRec>)> = vec![];
            for (out, _, _, uns) in results {
                sub.extend(out);
                ctx.unsupported.extend(uns);
            }
            sub.sort_by_key(|e| e.0);
            let mut sub = sub.into_iter().peekable();
            for i in next_item..=last {
                match items[i].take() {
                    Some(Item::D(r)) => splice(ctx, vec![r]),
                    Some(Item::T(..)) => {
                        let recs = if sub.peek().is_some_and(|e| e.0 == i) { sub.next().unwrap().1 } else { vec![] };
                        splice(ctx, recs);
                    }
                    None => {}
                }
            }
            next_item = last + 1;
        }
        if !ok {
            // roll back what earlier windows drew or grouped
            if let Some(b) = backup {
                ctx.out = b;
            }
            if let (Some(d), Some(n0)) = (ctx.deferred.as_mut(), def0) {
                d.truncate(n0);
            }
            if runaway.load(Ordering::Relaxed) {
                // a speculative task ran away: sequential, no deeper attempt
                break;
            }
            last_tasks = tasks.len();
            continue;
        }
        // the items after the last task
        for i in next_item..items.len() {
            if let Some(Item::D(r)) = items[i].take() {
                splice(ctx, vec![r]);
            }
        }
        return true;
    }
    *ctx.vars.borrow_mut() = vars0;
    ctx.unsupported.truncate(unsup0);
    false
}

pub fn render(rt: &mut Runtime, n: &Node, seed: u32) -> Image {
    render_inner(rt, n, seed)
}


fn render_inner(rt: &mut Runtime, n: &Node, seed: u32) -> Image {
    let (w, h) = n.size();
    let bg = rt.param(n, "background", seed);
    let hurst = rt.param(n, "hurst", seed).map_or(1.0, |v| v[0]);
    let opmult = rt.param(n, "opacitymult", seed).map_or(1.0, |v| v[0]);
    let four = |v: Vec<f32>| [v[0], v.get(1).copied().unwrap_or(v[0]), v.get(2).copied().unwrap_or(v[0]), v.get(3).copied().unwrap_or(v[0])];
    let roi = rt.param(n, "renderroi", seed).map(|r| {
        let t = rt.param(n, "tilingroi", seed).map_or([0.0, 1.0, 0.0, 1.0], four);
        (four(r), t)
    });
    let fill = if n.color { bg.as_ref().map_or([0.0; 4], |v| [v[0], v[1], v[2], v[3]]) } else { Image::gray(bg.as_ref().map_or(0.0, |v| v[0])) };
    let quantized_color = n.color && n.format() == 0;
    let quantized_gray = !n.color && n.format() == 0;
    let out = {
        let mut out = if let crate::program::Slot::Input(k) = n.param("background") {
            rt.images[*k].as_ref().map_or_else(|| Image::new(w, h, n.color, fill), |im| im.resized(w, h))
        } else {
            Image::new(w, h, n.color, fill)
        };
        if quantized_color || quantized_gray { out.quantize(0); }
        out
    };
    let inputs = build_host_chains(rt, n);
    let md = max_depth(rt.p, n.data, 0, &mut vec![]);
    let rtr: &Runtime = rt;
    let input_formats = n.inputs.iter().map(|&k| rtr.p.nodes[k].format()).collect();
    // Draw order (scratch/fb/fxorder*.py, alpha blending; roadsubstance001 2603 exact): stamps are
    // drawn in groups — generated patterns by kind ascending (a disc drawn first still ends above
    // a square), then images; images keep traversal order unless any image quadrant of the tree
    // (even on an untaken switch branch) takes its index from a function, then by index ascending.
    // Traversal order within a group. Draws are deferred only when there is more than one group.
    let mut acc = (std::collections::BTreeSet::new(), false, false);
    scan_groups(rt.p, n.data, &mut std::collections::HashSet::new(), &mut acc);
    let (kinds, has_img, dyn_img) = acc;
    let ngroups = kinds.len() + has_img as usize;
    let regroup = ngroups > 1 || dyn_img;
    let mut ctx = Ctx { deferred: if regroup { Some(vec![]) } else { None }, collect: None, snaps: vec![], snap_budget: 0, spec: None, work: 0, visits: 0, track: None, call_depth: 0, split_at: u32::MAX, rt: rtr, p: rtr.p, out, target_size: (w, h), color: n.color, quantized_color, quantized_gray, max_depth: md, hurst, opmult, roi, wrap: (n.b3 & 1 != 0, n.b3 & 2 != 0), inputs: std::sync::Arc::new(inputs), input_formats, funcs: Default::default(), weights: vec![], bufs: Default::default(), vars: std::cell::RefCell::new(rtr.node_vars.clone()), unsupported: vec![] };
    ctx.weights = (0..64).map(|d| ctx.weight_calc(d)).collect();
    let root = State { depth: 0, center: [0.5, 0.5], seed: seed & M24, branch: [0.0, 0.0], number: 0.0 };
    let par = traverse_parallel(&mut ctx, n.data, root);
    if !par {
        ctx.node(n.data, root);
    }
    if let Some(mut d) = ctx.deferred.take() {
        let nin = ctx.inputs.len().max(1) as u32;
        if regroup { d.sort_by_key(|e| if e.0 == 2 { (1u32, if dyn_img { e.1.min(nin - 1) } else { 0 }) } else { (0, e.1) }); }
        for (src, index, fl, c, sz, rv, sv, op, bm, wt) in d {
            ctx.draw(src, index, fl, c, sz, rv, sv, &op, bm, wt);
        }
    }
    let Ctx { mut out, unsupported, .. } = ctx;
    if !n.color && n.format() == 2 {
        use rayon::prelude::*;
        // Gray half targets accumulate in f32, then truncate to half. Prequantizing the
        // background or rounding the final half to nearest both fail the random-layer probe.
        out.px.par_chunks_mut(16_384).for_each(|chunk| {
            for p in chunk { *p = Image::gray(crate::image::half_trunc(p[0])); }
        });
    } else if n.color && n.format() == 2 {
        use rayon::prelude::*;
        // color half targets too (feather_generator 48, max-blended points, frozen inputs:
        // one half ulp on a quarter of the pixels with nearest-even)
        out.px.par_chunks_mut(16_384).for_each(|chunk| {
            for p in chunk { *p = p.map(crate::image::half_trunc); }
        });
    }
    for u in unsupported {
        rt.unsupported.push((n.index, u));
    }
    out
}

fn build_host_chains(rt: &Runtime, n: &Node) -> Vec<std::sync::Arc<InputChain>> {
    // one mip chain per distinct (image, format): inputs that are the same image (one node
    // connected several times, or identical uniform expansions) share it; its level 0 is the
    // image itself (8192² inputs: 1 GiB each not copied)
    let mut built: Vec<(std::sync::Arc<Image>, u32, std::sync::Arc<InputChain>)> = vec![];
    n.inputs
        .iter()
        .map(|&k| {
            let fmt = rt.p.nodes[k].format();
            let Some(img) = rt.images[k].clone() else {
                return std::sync::Arc::new(InputChain::Host(crate::image::mips_shared(std::sync::Arc::new(Image::new(1, 1, false, [0.0; 4])), fmt)));
            };
            if let Some((_, _, chain)) = built.iter().find(|(s, f, _)| std::sync::Arc::ptr_eq(s, &img) && *f == fmt) {
                return chain.clone();
            }
            let chain = std::sync::Arc::new(InputChain::Host(crate::image::mips_shared(img.clone(), fmt)));
            built.push((img, fmt, chain.clone()));
            chain
        })
        .collect()
}
