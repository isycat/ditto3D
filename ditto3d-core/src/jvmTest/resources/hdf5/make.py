"""Makes the containers that Hdf5FileTest reads, with an ordinary HDF5 library: pip install h5py numpy, then python make.py."""

import h5py
import numpy as np


def content(size):
    return ((np.arange(size) * 7 + size) % 251).astype(np.uint8)


def fill(file):
    file.create_dataset("small.bin", data=content(100))
    file.create_dataset("empty.bin", data=content(0))
    file.create_dataset("a/b/chunked.bin", data=content(5000), chunks=(64,), maxshape=(None,))
    file["a/b/chunked.bin"].attrs["note"] = content(16)
    shrunk = file.create_dataset("a/b/shrunk.bin", data=content(1000), chunks=(128,), maxshape=(None,))
    shrunk.resize((300,))
    file.create_dataset("a/b/unwritten.bin", shape=(200,), dtype=np.uint8, chunks=(64,))
    file.create_dataset("a/wide.bin", data=np.arange(10, dtype=np.uint16))
    file.create_dataset("a/packed.bin", data=content(1000), chunks=(64,), compression="gzip")
    for i in range(60):
        file.create_dataset(f"many/file-{i:03d}", data=content(i))


for name, versions, block in (("old", "earliest", 0), ("new", ("v108", "v108"), 0), ("offset", "earliest", 512)):
    with h5py.File(f"{name}.h5", "w", libver=versions, userblock_size=block) as file:
        fill(file)
