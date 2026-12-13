# Photo Particles

**English** | [简体中文](README.zh-CN.md)

A Minecraft Fabric mod that adds two blocks: the Photo Block and the Video Block. Right-click a block to open an in-game file browser, pick an image or a GIF, and it is displayed as a backlit picture above the block.

The picture is drawn as a dynamic texture on a block entity instead of being assembled from particles, so edges stay clean and there is no line-by-line sweep.

## The blocks

**Photo Block**: right-click to pick an image. Supports png, jpg, jpeg, bmp and gif. The image is downscaled so its longest side is at most 384 pixels, and it is drawn at 144 pixels per block with nearest-neighbour sampling to keep pixels sharp.

**Video Block**: right-click to pick a GIF or an MP4 and loop it. The file is parsed on the client into up to 40 frames at 192 px on the longest side, then uploaded to the server and stored in the block, so every player on the map can see it playing. Parsing runs on a background thread with a progress readout, and the block screen can be closed while it works.

Both blocks render emissive, so they never get darker at night, underground or in dim rooms. The picture faces the direction you were facing when you placed the block.

Both blocks share a display style: brightness, opacity, scale, and horizontal/vertical offset. The sliders live under the preview in the upload screen; "Apply Style" changes a placed block without uploading the picture again. Offsets move the plane past the block edge, so a wall of blocks can be used to piece together a larger picture.

The Photo Block screen can also edit the picture before sending it: rotate 90° left/right, flip horizontally/vertically, crop by dragging a box on the preview, and an eyedropper that turns every pixel near the clicked colour transparent. "Reset" goes back to the file as decoded.

A Photo Block can also hold an album of up to 8 pictures. "Add to Album" queues the current picture, the interval slider sets the switch time (1–20 s), and sending uploads the whole album, which then cycles like a slideshow.

The Video Block screen has playback controls: pause/resume, loop on/off, restart, and a 25–400% speed slider. Sneak + right-click a Video Block to pause or resume it without opening the screen. Playback state is saved with the world and shared with every player.

MP4 audio tracks play too. The AAC track is decoded, downmixed to mono and resampled to match the 10 fps picture, then stored with the block (2 MB cap). Each client plays it locally with falloff up to 32 blocks, so nearby players hear the same thing. GIFs and videos without an AAC track play silently.

**Web Block**: right-click, type a URL, and the page is rendered by a real Chromium engine. The mod drives the system Edge/Chrome in headless mode over the DevTools protocol — no bundled engine and no extra download. The screen has scroll position, refresh interval and render width sliders plus a preview. Captured pixels are saved in the block, so players without a browser still see the page. With a refresh interval set, nearby clients re-capture the page automatically.

## Requirements

- Minecraft 26.2

- Fabric Loader 0.19.5 or newer

- Fabric API

- Java 25
- For the Web Block: Microsoft Edge or Google Chrome installed on the client (headless mode is used)

## Installation

Drop `build/libs/photoparticles-0.10.0.jar` into `.minecraft/mods`. Fabric API must be there as well.

## Building

```
gradlew build
```

Requires JDK 25 on Windows. The output is not remapped, so it can be dropped straight into a Fabric installation.

## Known limitations

- Video supports GIF and MP4 only. MP4 decoding is pure Java (JCodec bundled), so it handles H.264; other codecs are not supported. Audio supports AAC tracks (the common MP4 case).
- Parsed video data must be 8 MB or smaller and audio 2 MB or smaller, since they are uploaded to the server and saved with the world. Longer or larger clips are sampled down to 40 frames first.

- Photo pixels are stored in the block entity and saved with the world. One image is at most 384×384, an album is at most 8 pictures (each downscaled to 256 px when queued), and many of them will increase save size.

- Runtimes without `java.desktop` (some Android launchers such as FCL) cannot decode images. The mod detects this and falls back to the plain block model instead of crashing, but no picture is shown.

- The Web Block is a periodic screenshot, not a live browser: animations only advance when the picture refreshes, and clicking on the block does not click the page. Without Edge/Chrome the block shows the last captured picture and stops refreshing.

## License

MIT, see [LICENSE](LICENSE). Version history is in [CHANGELOG.md](CHANGELOG.md).
