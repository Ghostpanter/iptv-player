"""Layout mock of the EPG guide using the same dp sizes/colours as EpgGridView.
Not a device screenshot: no emulator/KVM is available on the build box."""
from PIL import Image, ImageDraw, ImageFont
D = 2.0
W, H = int(760 * D), int(360 * D)
REG = "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc"
BOLD = "/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc"
def f(sp, bold=False): return ImageFont.truetype(BOLD if bold else REG, int(sp * D), index=2)
def dp(v): return int(v * D)
def rgba(h, a=255): h = h.lstrip('#'); return tuple(int(h[i:i+2], 16) for i in (0, 2, 4)) + (a,)
TOP, AXIS, ROW, COLW = dp(118), dp(30), dp(46), dp(172)
HEAD = TOP + AXIS
PPM = 2.6 * D
text, muted, accent, warm, div = rgba('#E8F1EC'), rgba('#8FA39A'), rgba('#2BB673'), rgba('#E6B84D'), rgba('#1C2A25')
img = Image.new('RGBA', (W, H), rgba('#3a4a55'))
# fake video background
bg = ImageDraw.Draw(img)
for y in range(H): bg.line([(0, y), (W, y)], fill=(40 + y // 20, 60 + y // 25, 70 + y // 30, 255))
ov = Image.new('RGBA', (W, H), (0, 0, 0, 0)); d = ImageDraw.Draw(ov)
d.rectangle([0, 0, W, H], fill=rgba('#0C1210', 0xB3))
d.rectangle([0, 0, W, HEAD], fill=rgba('#161E1B', 0xE0))
start_min = 11 * 60 + 30; now_min = 12 * 60 + 18
def x_of(m): return COLW + int((m - start_min) * PPM)
# header info (left)
L = dp(16); d.rounded_rectangle([L, dp(14), L + dp(52), dp(66)], dp(6), fill=rgba('#1E2925'))
d.text((L + dp(14), dp(30)), "TV", font=f(13, True), fill=muted)
tl = L + dp(52) + dp(16)
d.text((tl, dp(24) - dp(13)), "15  CCTV-13 新闻  ·  央视", font=f(11), fill=muted)
d.text((tl + d.textlength("15  CCTV-13 新闻  ·  央视", font=f(11)) + dp(6), dp(11)), "★", font=f(11), fill=warm)
d.text((tl, dp(48) - dp(19)), "新闻30分", font=f(18, True), fill=text)
meta = "12:00 — 12:33   33分钟"; d.text((tl, dp(68) - dp(13)), meta, font=f(12), fill=text)
bl = tl + d.textlength(meta, font=f(12)) + dp(14); br = bl + dp(140); by = dp(63)
d.rounded_rectangle([bl, by - dp(1.5), br, by + dp(1.5)], dp(1.5), fill=div)
d.rounded_rectangle([bl, by - dp(1.5), bl + (br - bl) * 18 / 33, by + dp(1.5)], dp(1.5), fill=accent)
d.text((tl, dp(86) - dp(12)), "午间新闻资讯，国内国际要闻速览……", font=f(11), fill=muted)
d.text((tl, dp(102) - dp(12)), "稍后：12:33  法治在线", font=f(11), fill=muted)
# clock (right)
rx = W - dp(16)
for s, sz, y, col, b in (("12:18", 26, dp(40), text, True), ("12月1日 周二", 12, dp(57), muted, False)):
    ft = f(sz, b); d.text((rx - d.textlength(s, font=ft), y - int(sz * D * 1.05)), s, font=ft, fill=col)
d.line([0, TOP, W, TOP], fill=div, width=1)
# axis
d.text((dp(10), TOP + dp(7)), "今天", font=f(12), fill=muted)
for m in range(start_min, start_min + 360, 30):
    x = x_of(m)
    if x > W: break
    d.text((x + 6, TOP + dp(7)), f"{m // 60:02d}:{m % 60:02d}", font=f(12), fill=muted)
    d.line([x, HEAD - dp(8), x, HEAD], fill=div)
d.line([0, HEAD, W, HEAD], fill=div)
rows = [("13", "CCTV-11 戏曲", [(690, 740, "狂飙11"), (740, 800, "青春戏苑")]),
        ("14", "CCTV-12 社会与法", [(700, 720, "生命线"), (720, 760, "一线"), (760, 820, "电视剧")]),
        ("15", "CCTV-13 新闻", [(720, 753, "新闻30分"), (753, 780, "法治在线"), (780, 840, "新闻直播间")]),
        ("16", "CCTV-14 少儿", [(690, 830, "动漫世界")]),
        ("17", "CCTV-15 音乐", [(700, 760, "民歌·中国"), (760, 840, "精彩音乐汇")])]
d.rectangle([0, HEAD, COLW, H], fill=rgba('#161E1B', 0xD3))
for i, (num, name, progs) in enumerate(rows):
    top = HEAD + i * ROW; focus = i == 2
    if focus: d.rectangle([0, top, COLW, top + ROW], fill=rgba('#1E4A38'))
    d.text((dp(8), top + ROW // 2 - dp(8)), num, font=f(11, True), fill=text if focus else muted)
    d.rounded_rectangle([dp(36), top + ROW // 2 - dp(14), dp(64), top + ROW // 2 + dp(14)], dp(6), fill=rgba('#1E2925'))
    d.text((dp(72), top + ROW // 2 - dp(10)), name, font=f(13, True), fill=text)
    for a, b, t in progs:
        x0, x1 = max(x_of(a), COLW) + 2, x_of(b) - 2
        live = a <= now_min < b
        col = rgba('#1E4A38', 0xCC) if live else (rgba('#1A2420', 0xB3) if b <= now_min else rgba('#24352F', 0xCC))
        d.rounded_rectangle([x0, top + dp(4), x1, top + ROW - dp(4)], dp(3), fill=col)
        d.text((x0 + dp(6), top + ROW // 2 - dp(9)), t, font=f(13, True), fill=text)
        if focus and t == "新闻30分":
            d.rounded_rectangle([x0 - 1, top + dp(2), x1 + 1, top + ROW - dp(2)], dp(3), outline=accent, width=dp(2.5))
    d.line([0, top + ROW, W, top + ROW], fill=div)
nx = x_of(now_min); d.line([nx, TOP, nx, H], fill=warm, width=dp(2))
d.line([COLW, TOP, COLW, H], fill=div)
img = Image.alpha_composite(img, ov).convert('RGB')
img.save('/workspace/jsott-player/dist/epg-preview.png')
print(img.size)
