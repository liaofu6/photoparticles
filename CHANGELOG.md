# Changelog

## 0.10.0

- Performance pass for the Web Block.

- Page captures are no longer sent inside block/chunk update packets. The block only syncs its URL, size and a version number; clients request the picture once and cache it, which removes the big packets that made walking around stutter.

- The headless browser now starts with background networking, component updates, crash reporting and pings disabled, a single renderer process and a 256 MB JS heap cap.

- The browser is closed automatically after 60 seconds without captures (30 seconds when leaving the world), so it no longer sits in memory all session.

- Block textures now release with their chunk instead of accumulating for the whole session.

## 0.9.2

- Fixed Web Block uploads being stored as 0×0. Frame validation still used the photo limit of 384 px, so any capture wider than that was rejected and the block ended up empty; the frame limit is now 1024 px while photo uploads keep their own 384 px limit.

## 0.9.1

- Fixed the Web Block failing with "browser startup timed out" in game. The browser is now started on a fixed free port and confirmed through the HTTP DevTools endpoint, instead of watching the profile's DevToolsActivePort file and the launcher process — Edge's relaunch stub exits early and made that check give up too soon.

- DevTools responses are now parsed allowing whitespace after the colon, since Edge pretty-prints /json/version.

- Browser startup is retried once, waits up to 45 seconds, uses a fresh profile per launch, and kills leftover child processes on close.

## 0.9.0

- New Web Block: right-click, type a URL, and the page is rendered by a real Chromium engine and shown on the block.

- Rendering goes through the system Edge/Chrome in headless mode over the DevTools protocol (no bundled engine, no extra download). Scroll position, wait-for-load and screenshot capture are all driven explicitly.

- The screen has a URL field plus scroll position, refresh interval and render width sliders (192–1024 px, adjustable), a preview, and a "Refresh Preview" button.

- "Manual + auto refresh": set a refresh interval (0–60 s) and any nearby client with a browser re-captures the page automatically; 0 means manual only.

- Captured pixels are stored in the block and synced, so players without a browser still see the page.

- URLs are unrestricted in principle (http, https, file, about); the browser is started with an isolated temporary profile.

## 0.8.0

- Video Block can play the audio track of an MP4. AAC audio is decoded with the bundled JAAD decoder, downmixed to mono and resampled so it lines up with the 10 fps picture.

- Audio is uploaded and stored with the block (up to 2 MB), so every nearby player hears it, not just the one who picked the file.

- Each client plays the sound locally with distance falloff up to 32 blocks, follows the playhead, and stops when the block is paused, removed or out of range.

- Speed changes try to follow via the mixer's sample-rate control; when the mixer does not support it the audio keeps its original speed.

- GIFs and MP4s without an AAC track simply play silently, and runtimes without a sound mixer keep the video working.

## 0.7.0

- Video Block gets playback controls: pause/resume, loop on/off, and restart from the first frame.

- A speed slider (25–400%) changes playback speed without making the picture jump, because the playhead is re-anchored when the speed changes.

- Sneak + right-click a Video Block to pause or resume it on the spot.

- Playback state (speed, loop, pause, playhead) is saved and synced, so every player sees the same frame.

## 0.6.0

- Photo Block can hold an album of up to 8 pictures and cycle through them, like a slideshow.

- "Add to Album" queues the picture being edited; "Clear Album" empties the queue. Sending with a non-empty album uploads the whole album at once.

- A new "interval" slider sets the switch time from 1 to 20 seconds.

- Each frame keeps its own textures on the client, so switching frames does not re-decode or re-upload anything.

- Old single-picture worlds still load: the legacy width/height/pixels fields are read as a one-frame album.

## 0.5.0

- The Photo Block screen can rotate the picture 90° left or right, flip it horizontally or vertically, and crop it by dragging a box on the preview.

- Eyedropper transparency: click a colour in the preview and every pixel close to it becomes transparent, which is handy for knocking out a flat background.

- "Reset" restores the picture to the file as decoded, before any edits.

## 0.4.0

- Photo and Video Blocks share a display style: brightness, opacity, scale, horizontal offset and vertical offset.

- The upload screen shows five sliders under the preview. Click a track to set a value, scroll over it to fine-tune.

- "Apply Style" updates a placed block without uploading the picture again.

- Display orientation is now saved with the block entity, so it survives a world reload for every player.

## 0.2.0

- Photos are now decoded up to 384 px on the longest side and drawn at 144 px per block, so the same picture is sharper without getting bigger in the world.

- Downscaling switched to area averaging, which keeps more detail than picking single pixels.

- Video Block now plays GIFs up to 224 px on the longest side, up to 60 frames.

- The GIF is uploaded to the server and stored in the block entity. Every player on the map can see it playing, not just the one who picked the file. GIFs are limited to 1 MB.

## 0.1.0 — first release

- Photo Block and Video Block, both opened by right-clicking into an in-game file browser that can browse every drive.

- Photos are drawn as a dynamic texture on the block entity instead of particles, up to 256 px on the longest side at 96 px per block.

- Video Block loops GIFs up to 160 px on the longest side, reading the local file on the client.

- Both blocks render emissive, so they stay at full brightness at night and underground.

- Picture orientation follows the direction you face when placing the block.

- On runtimes without `java.desktop` (some Android launchers) image decoding is unavailable; the mod detects this and shows the plain block model instead of crashing.

***

# 更新日志

## 0.10.0

- 网页方块性能优化。

- 截图不再塞进方块/区块同步包。方块只同步网址、尺寸和版本号，客户端需要时单独请求一次并缓存，走路加载区块时不再被大包拖慢。

- 无头浏览器启动参数精简：关闭后台联网、组件更新、崩溃上报和 pings，限制为单渲染进程、JS 堆上限 256 MB。

- 连续 60 秒没有抓图就自动关闭浏览器（离开世界后 30 秒），不再整局常驻内存。

- 方块纹理现在随区块卸载一起释放，不会整局累积。

## 0.9.2

- 修复网页方块发送后变成 0×0 的问题。帧校验还在用照片的 384 像素上限，宽于 384 的截图会被直接判为无效，方块最后是空的；现在帧上限放宽到 1024，照片上传仍然限制 384。

## 0.9.1

- 修复网页方块在游戏里报“浏览器启动超时”的问题。改为固定挑一个空闲端口启动浏览器，再用 HTTP 调试接口确认就绪，不再盯配置目录里的 DevToolsActivePort 文件和启动外壳进程——Edge 的启动外壳会先退出，导致判断过早放弃。

- 解析 DevTools 返回时允许冒号后有空格，Edge 的 /json/version 是带缩进的。

- 浏览器启动失败会自动重试一次，最长等 45 秒，每次用全新配置目录，关闭时连带结束子进程。

## 0.9.0

- 新增网页方块：右键打开界面填网址，页面由真实 Chromium 内核渲染后显示在方块上。

- 渲染走系统自带的 Edge/Chrome 无头模式，通过 DevTools 协议控制，不打包内核、不用额外下载；滚动位置、等待加载、截图都是显式控制的。

- 界面提供网址输入框，以及滚动位置、刷新间隔、渲染宽度（192–1024 px，可调）三条滑杆，带预览和“刷新预览”按钮。

- 手动 + 自动刷新：刷新间隔设 0–60 秒后，附近任意有浏览器的客户端会按间隔自动重新截图；设 0 就是只手动刷新。

- 截图存进方块并同步，没有浏览器的玩家也能看到页面。

- 网址原则上不限制（http、https、file、about），浏览器用独立的临时配置目录启动。

## 0.8.0

- 视频方块能播放 MP4 的音轨。AAC 音轨用内置的 JAAD 解码器解出，混成单声道并重采样，时间轴和 10 fps 的画面对齐。

- 音频会随方块的视频数据一起上传并保存（上限 2 MB），附近所有玩家都听得到，不只是选文件的人。

- 声音由每个客户端本地播放，32 格内按距离衰减，跟随播放头；方块暂停、被拆掉或走远就停。

- 变速时尝试通过混音器的采样率控制跟随；混音器不支持时音频保持原速。

- GIF 和没有 AAC 音轨的 MP4 就是静音播放，没有音频输出的运行环境也不影响视频。

## 0.7.0

- 视频方块新增播放控制：暂停/继续、循环开关、从头播放。

- 新增播放速度滑杆（25–400%），变速时会把播放位置重新锚定，画面不会跳帧。

- 潜行右键视频方块可以直接暂停/继续。

- 播放状态（速度、循环、暂停、播放位置）会随方块保存并同步，所有玩家看到的帧一致。

## 0.6.0

- 照片方块支持相册，最多存 8 张图，按设定间隔轮播，像个幻灯片。

- “加入相册”把当前编辑好的图排进队列，“清空相册”清空队列；相册不为空时点发送会上传整个相册。

- 新增“切换间隔”滑杆，1 到 20 秒。

- 客户端每帧单独持有纹理，切换画面时不用重新解码或重新上传。

- 旧的单图存档还能正常读：老的宽高/像素字段会当成只有一帧的相册。

## 0.5.0

- 照片方块界面支持把图片左转/右转 90°、水平或垂直翻转，在预览上拖框即可裁剪。

- 吸管去色：点一下预览里的颜色，接近它的像素都会变透明，去纯色背景很方便。

- “重置”把图片还原成刚解码出来的原图，撤销所有编辑。

## 0.4.0

- 照片方块和视频方块共用一套显示样式：亮度、不透明度、缩放、水平偏移、垂直偏移。

- 上传界面在预览下方提供五个滑杆，点轨道设值，滚轮微调。

- “应用样式”可以在不重传图片的情况下更新已放置的方块。

- 显示朝向现在会随方块实体一起保存，重进世界后所有玩家看到的朝向都一致。

## 0.2.0

- 照片解析上限提到最长边 384 像素，显示密度 96 提升到每格 144 像素，同一张图更清晰，世界里的尺寸不变。

- 缩图算法改成区域平均，比直接抽点保留更多细节。

- 视频方块最长边提到 224 像素，最多 60 帧。

- GIF 本身会上传到服务器存进方块实体，服务器上所有玩家都能看到播放，不只是选文件的人。单个 GIF 限制 1 MB。

## 0.1.0 — 首个版本

- 新增照片方块和视频方块，右键打开游戏内文件浏览器，可以浏览所有磁盘。

- 照片不走粒子，改为方块实体上的动态贴图，最长边 256 像素，每格 96 像素。

- 视频方块循环播放 GIF，最长边 160 像素，读取的是客户端本地文件。

- 两种方块都是自发光渲染，夜里和地下也不会变暗。

- 显示朝向由放置时面对的方向决定。

- 缺少 `java.desktop` 的运行环境（部分安卓启动器）无法解码图片，模组会检测并只显示方块模型，不会崩溃。

