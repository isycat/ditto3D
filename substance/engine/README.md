# ditto3D's copy of the open-sbsar engine

Reads compiled Substance graphs (`.sbsar`) and renders their outputs on the processor.

From [open-sbsar](https://github.com/wtfmydarling/open-sbsar) 0.2.0, folder `lab/sdrt`, commit `1b49ad1`, by the
open-sbsar contributors, under the MIT or Apache-2.0 licence (`LICENSE-MIT`, `LICENSE-APACHE`, `NOTICE`). The changes
are under the same two licences. "Substance" is a trademark of Adobe Inc., which has nothing to do with this.

## What is changed

- Only the processor's path is kept. The graphics card's path, the command line, the lab's switches and measurements,
  and the rendering of single changed nodes are gone.
- A picture of more than 2^26 pixels is refused, and a mistake while a file is opened or rendered becomes an error.
- `Renderer::render` reports how many nodes are done.
- `expf` is taken from Arm's optimized-routines, so that every platform and the browser give the same pixels.
- The `image` package is replaced by `zune-jpeg`, which reads the JPEGs that the engine's own decoder doesn't.

None of this changes a pixel: with the graph's own settings and with others, the outputs are those of 0.2.0.

## Taking in a newer version

The source is trimmed by hand, so compare upstream's `lab/sdrt/src` between `1b49ad1` and the newer commit and carry
the differences over. Render the same files with both versions afterwards and compare the pixels.
