"""Makes the pictures that Jpeg2000Test reads, with OpenJPEG: pip install pillow numpy, then python make.py and opj_compress."""

import subprocess

import numpy as np


def samples(width, height, components, bits):
    """The formula that the test knows too: slopes and edges, and noise in one corner."""
    y, x = np.mgrid[0:height, 0:width]
    top = (1 << bits) - 1
    planes = []
    for c in range(components):
        value = (x * 37 * (c + 1) + y * 91) * (top // 255 + 1) // 8
        value = np.where((x // 13 + y // 9) % 2 == c % 2, value, top - value % (top + 1))
        noise = (x * 7919 + y * 104729 + c * 31) * 2654435761 >> 7
        value = np.where((x > width // 2) & (y > height // 2), noise, value)
        planes.append(value % (top + 1))
    return planes


def make(name, width, height, components, bits, *options):
    raw = f"{name}.raw"
    kind = np.dtype(">u2") if bits > 8 else np.dtype("u1")
    with open(raw, "wb") as file:
        for plane in samples(width, height, components, bits):
            file.write(plane.astype(kind).tobytes())
    shape = f"{width},{height},{components},{bits},u"
    subprocess.run(["opj_compress", "-i", raw, "-o", f"{name}.jp2", "-F", shape, *options], check=True)
    subprocess.run(["rm", raw], check=True)


make("rgba16", 150, 130, 4, 16, "-mct", "0")
make("rgb8", 97, 61, 3, 8)
make("gray8", 33, 200, 1, 8, "-n", "3")
make("tiles", 130, 90, 4, 8, "-t", "50,40", "-mct", "1")
make("layers", 90, 90, 1, 16, "-r", "20,5,1", "-p", "RLCP", "-c", "[32,32],[32,32],[64,64]", "-b", "16,16", "-SOP", "-EPH")
make("offset", 71, 45, 1, 8, "-d", "5,3", "-T", "2,1", "-t", "31,29", "-n", "3")
make("tiny", 1, 1, 1, 8, "-n", "1")
make("lossy", 40, 40, 1, 8, "-I", "-r", "4")
