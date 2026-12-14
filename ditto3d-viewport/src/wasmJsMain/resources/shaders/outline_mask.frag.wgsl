struct FragmentOutput {
    @location(0) maskVal: f32,
}

var<private> maskVal: f32;

fn main_1() {
    maskVal = 1f;
    return;
}

@fragment
fn main() -> FragmentOutput {
    main_1();
    let _e3 = maskVal;
    return FragmentOutput(_e3);
}
