"""FFmpeg rendering pipeline (server side). All functions are pure file-in/file-out so they
can be tested without the database. Output defaults: H.264 High / yuv420p, AAC 48 kHz stereo,
MP4 with +faststart."""
from __future__ import annotations

import json
import shutil
import subprocess
import tempfile
from dataclasses import dataclass
from pathlib import Path
from typing import Any

from app.config import get_settings

FONT_CANDIDATES = [
    "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
    "/usr/share/fonts/dejavu/DejaVuSans-Bold.ttf",
    "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf",
]

XFADE = {"fade": "fade", "dissolve": "dissolve", "slide": "slideleft", "zoom": "zoomin",
         "wipe": "wipeleft", "fadeblack": "fadeblack"}

RESOLUTION_SHORT_SIDE = {"480p": 480, "720p": 720, "1080p": 1080, "2160p": 2160}


class RenderError(Exception):
    pass


def font_path() -> str | None:
    for p in FONT_CANDIDATES:
        if Path(p).exists():
            return p
    return None


def run(args: list[str], timeout: int = 1800) -> None:
    s = get_settings()
    cmd = [s.ffmpeg_bin, "-hide_banner", "-loglevel", "error", "-y", *args]
    proc = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
    if proc.returncode != 0:
        raise RenderError(f"ffmpeg failed: {proc.stderr.strip()[-1500:]}")


def probe(path: str | Path) -> dict[str, Any]:
    s = get_settings()
    proc = subprocess.run(
        [s.ffprobe_bin, "-v", "error", "-show_format", "-show_streams", "-of", "json", str(path)],
        capture_output=True, text=True, timeout=60,
    )
    if proc.returncode != 0:
        raise RenderError(f"ffprobe failed: {proc.stderr.strip()}")
    data = json.loads(proc.stdout)
    v = next((st for st in data["streams"] if st["codec_type"] == "video"), None)
    a = next((st for st in data["streams"] if st["codec_type"] == "audio"), None)
    out: dict[str, Any] = {"duration": float(data["format"].get("duration", 0)),
                           "format": data["format"].get("format_name")}
    if v:
        num, den = (v.get("avg_frame_rate") or "0/1").split("/")
        out.update(width=v["width"], height=v["height"], video_codec=v["codec_name"],
                   fps=round(float(num) / float(den), 3) if float(den) else 0,
                   pix_fmt=v.get("pix_fmt"), profile=v.get("profile"))
    if a:
        out.update(audio_codec=a["codec_name"], sample_rate=int(a.get("sample_rate", 0)),
                   channels=a.get("channels"))
    return out


def output_size(aspect_ratio: str, resolution: str) -> tuple[int, int]:
    from app.schemas import ASPECT_RATIOS

    base_w, base_h = ASPECT_RATIOS[aspect_ratio]
    short = RESOLUTION_SHORT_SIDE[resolution]
    scale = short / min(base_w, base_h)
    w, h = round(base_w * scale), round(base_h * scale)
    return w - w % 2, h - h % 2


def _enc_video(fps: int, crf: int = 20) -> list[str]:
    return ["-c:v", "libx264", "-preset", "veryfast", "-crf", str(crf), "-profile:v", "high",
            "-pix_fmt", "yuv420p", "-r", str(fps)]


_ENC_AUDIO = ["-c:a", "aac", "-b:a", "160k", "-ar", "48000", "-ac", "2"]


def still_to_clip(image: Path, duration: float, w: int, h: int, fps: int, out: Path,
                  movement: str = "cinematic_pan") -> Path:
    """Animate a still with a slow pan (used by the demo video provider and as a fallback
    preview). Uses scale+crop with time expressions, which is cheap on CPU."""
    over_w, over_h = int(w * 1.12) // 2 * 2, int(h * 1.12) // 2 * 2
    dx, dy = over_w - w, over_h - h
    if movement in ("zoom_in", "close_up", "slow_motion"):
        x, y = f"{dx}/2*t/{duration}", f"{dy}/2*t/{duration}"
    elif movement in ("zoom_out", "wide_shot", "aerial_shot"):
        x, y = f"{dx}/2*(1-t/{duration})", f"{dy}/2*(1-t/{duration})"
    else:
        x, y = f"{dx}*t/{duration}", f"{dy}/2"
    vf = (f"scale={over_w}:{over_h}:force_original_aspect_ratio=increase,"
          f"crop={over_w}:{over_h},crop={w}:{h}:x='{x}':y='{y}',fps={fps},format=yuv420p")
    run(["-loop", "1", "-framerate", str(fps), "-i", str(image),
         "-f", "lavfi", "-i", "anullsrc=r=48000:cl=stereo",
         "-t", f"{duration:.3f}", "-vf", vf, *_enc_video(fps), *_ENC_AUDIO, "-shortest",
         str(out)])
    return out


def tone_speech_placeholder(text: str, out: Path, speed: float = 1.0) -> Path:
    """DEMO voice: a soft syllable-like tone pattern whose length tracks the text length.
    It is not speech and is labelled as demo audio everywhere it surfaces."""
    words = max(1, len(text.split()))
    duration = max(0.8, words / (2.6 * speed))
    expr = "0.18*sin(2*PI*220*t)*(0.55+0.45*sin(2*PI*4*t))"
    run(["-f", "lavfi", "-i", f"aevalsrc='{expr}':s=48000:d={duration:.2f}",
         "-af", f"afade=t=in:d=0.05,afade=t=out:st={max(0, duration - 0.1):.2f}:d=0.1",
         "-ac", "2", "-c:a", "libmp3lame", "-b:a", "128k", str(out)])
    return out


@dataclass
class ClipSpec:
    video: Path
    duration: float  # duration this clip occupies in the timeline (before transition overlap)
    trim_start: float = 0.0
    speed: float = 1.0
    volume: float = 1.0
    audio_tracks: list[dict[str, Any]] | None = None  # [{path, start, volume}] relative to clip
    crop: dict[str, int] | None = None  # optional {w,h,x,y} in source pixels
    rotate: int = 0  # 0/90/180/270
    filter: str | None = None  # named colour filter
    brightness: float = 0.0
    contrast: float = 1.0
    saturation: float = 1.0


COLOR_FILTERS = {
    "none": "",
    "warm": "colorbalance=rs=0.08:gs=0.02:bs=-0.06",
    "cool": "colorbalance=rs=-0.06:bs=0.08",
    "noir": "hue=s=0,eq=contrast=1.25",
    "vintage": "curves=preset=vintage",
    "vivid": "eq=saturation=1.35:contrast=1.08",
    "cinematic": "eq=contrast=1.1:saturation=0.9,colorbalance=rs=0.04:bs=0.05",
}


def normalize_clip(spec: ClipSpec, w: int, h: int, fps: int, out: Path, pad_to: float) -> Path:
    """Re-encode one timeline clip to the output geometry, with its scene audio mixed in.
    `pad_to` is the encoded length (clip duration + transition overlap)."""
    vf: list[str] = []
    if spec.crop:
        c = spec.crop
        # clamp to the source so a crop made for another clip size can't fail the render
        vf.append(f"crop='min({int(c['w'])},iw)':'min({int(c['h'])},ih)':"
                  f"'min({int(c['x'])},iw-out_w)':'min({int(c['y'])},ih-out_h)'")
    if spec.rotate in (90, 270):
        vf.append("transpose=1" if spec.rotate == 90 else "transpose=2")
    elif spec.rotate == 180:
        vf.append("transpose=1,transpose=1")
    if spec.speed != 1.0:
        vf.append(f"setpts=PTS/{spec.speed}")
    vf.append(f"scale={w}:{h}:force_original_aspect_ratio=increase,crop={w}:{h},setsar=1")
    if spec.filter and COLOR_FILTERS.get(spec.filter):
        vf.append(COLOR_FILTERS[spec.filter])
    if spec.brightness or spec.contrast != 1.0 or spec.saturation != 1.0:
        vf.append(f"eq=brightness={spec.brightness}:contrast={spec.contrast}:"
                  f"saturation={spec.saturation}")
    vf.append(f"fps={fps},tpad=stop_mode=clone:stop_duration={pad_to + 1:.3f},format=yuv420p")

    inputs = ["-ss", f"{spec.trim_start:.3f}", "-i", str(spec.video)]
    tracks = spec.audio_tracks or []
    for t in tracks:
        inputs += ["-i", str(t["path"])]
    has_src_audio = "audio_codec" in probe(spec.video)
    amix_inputs = []
    af_parts = []
    if has_src_audio and spec.volume > 0:
        atempo = f",atempo={spec.speed}" if spec.speed != 1.0 and 0.5 <= spec.speed <= 2.0 else ""
        af_parts.append(f"[0:a]aresample=48000,volume={spec.volume}{atempo}[a0]")
        amix_inputs.append("[a0]")
    for i, t in enumerate(tracks, start=1):
        delay = int(max(0.0, float(t.get("start", 0))) * 1000)
        af_parts.append(f"[{i}:a]aresample=48000,volume={t.get('volume', 1.0)},"
                        f"adelay={delay}|{delay}[a{i}]")
        amix_inputs.append(f"[a{i}]")
    af_parts.append("anullsrc=r=48000:cl=stereo[silence]")
    amix_inputs.append("[silence]")
    af_parts.append(f"{''.join(amix_inputs)}amix=inputs={len(amix_inputs)}:duration=longest:"
                    f"normalize=0,apad,atrim=0:{pad_to:.3f}[aout]")
    graph = f"[0:v]{','.join(vf)},trim=0:{pad_to:.3f},setpts=PTS-STARTPTS[vout];" + ";".join(af_parts)
    run([*inputs, "-filter_complex", graph, "-map", "[vout]", "-map", "[aout]",
         "-t", f"{pad_to:.3f}", *_enc_video(fps), *_ENC_AUDIO, str(out)])
    return out


def join_clips(clips: list[Path], durations: list[float], transition: str, td: float,
               fps: int, out: Path) -> Path:
    """Join normalized clips. Each clip i (except the last) is `durations[i] + td` long so
    that with transitions the total equals sum(durations)."""
    if len(clips) == 1 or transition == "none" or td <= 0:
        lst = out.with_suffix(".txt")
        lst.write_text("".join(f"file '{c.resolve()}'\n" for c in clips))
        run(["-f", "concat", "-safe", "0", "-i", str(lst), "-c", "copy", str(out)])
        return out
    name = XFADE.get(transition, "fade")
    inputs: list[str] = []
    for c in clips:
        inputs += ["-i", str(c)]
    vparts, aparts = [], []
    prev_v, prev_a = "[0:v]", "[0:a]"
    offset = 0.0
    for i in range(1, len(clips)):
        offset += durations[i - 1]
        vlabel, alabel = f"[v{i}]", f"[a{i}]"
        vparts.append(f"{prev_v}[{i}:v]xfade=transition={name}:duration={td}:"
                      f"offset={offset:.3f}{vlabel}")
        aparts.append(f"{prev_a}[{i}:a]acrossfade=d={td}{alabel}")
        prev_v, prev_a = vlabel, alabel
    graph = ";".join(vparts + aparts)
    run([*inputs, "-filter_complex", graph, "-map", prev_v, "-map", prev_a,
         *_enc_video(fps), *_ENC_AUDIO, str(out)])
    return out


def _srt_time(t: float) -> str:
    ms = int(round(t * 1000))
    h, ms = divmod(ms, 3_600_000)
    m, ms = divmod(ms, 60_000)
    s, ms = divmod(ms, 1000)
    return f"{h:02d}:{m:02d}:{s:02d},{ms:03d}"


def write_srt(cues: list[dict[str, Any]], out: Path) -> Path:
    lines = []
    for i, c in enumerate(cues, start=1):
        lines += [str(i), f"{_srt_time(c['start'])} --> {_srt_time(c['end'])}", c["text"], ""]
    out.write_text("\n".join(lines), encoding="utf-8")
    return out


def _esc_drawtext(s: str) -> str:
    return s.replace("\\", "\\\\").replace(":", "\\:").replace("'", "\u2019").replace("%", "\\%")


def finalize(joined: Path, out: Path, *, fps: int, w: int, h: int, music: Path | None = None,
             music_volume: float = 0.15, srt: Path | None = None, burn_subtitles: bool = False,
             watermark_text: str | None = None, logo: Path | None = None,
             original_audio: Path | None = None, target_duration: float | None = None) -> Path:
    """Final pass: background music, subtitles, AI-disclosure watermark, logo, and the
    'Keep Original Audio' path (original audio is never re-timed or replaced)."""
    inputs = ["-i", str(joined)]
    vchain = ["[0:v]null"]
    idx = 1
    font = font_path()
    if burn_subtitles and srt:
        # libass scales SRT styles to a 288-line canvas, so sizes here are relative to 288.
        font_size = 9 if h > w else 14
        style = (f"FontName=DejaVu Sans,FontSize={font_size},Bold=1,PrimaryColour=&H00FFFFFF,"
                 "OutlineColour=&H80000000,BorderStyle=1,Outline=1,Shadow=0,MarginV=36,"
                 "MarginL=16,MarginR=16,Alignment=2")
        srt_esc = str(srt.resolve()).replace("\\", "/").replace(":", "\\:").replace("'", "\\'")
        vchain.append(f"subtitles='{srt_esc}':force_style='{style}'")
    if watermark_text and font:
        size = max(14, h // 60)
        vchain.append(f"drawtext=fontfile='{font}':text='{_esc_drawtext(watermark_text)}':"
                      f"fontcolor=white@0.75:fontsize={size}:x=w-tw-{size}:y={size}:"
                      f"box=1:boxcolor=black@0.35:boxborderw={size // 3}")
    vgraph = ",".join(vchain) + "[vbase]"
    graph = [vgraph]
    vlabel = "[vbase]"
    if logo:
        inputs += ["-i", str(logo)]
        lw = w // 6
        graph.append(f"[{idx}:v]scale={lw}:-1[logo];{vlabel}[logo]overlay=24:24[vlogo]")
        vlabel = "[vlogo]"
        idx += 1
    if original_audio:
        # Keep Original Audio: map the uploaded audio verbatim, video is held/trimmed to it.
        inputs += ["-i", str(original_audio)]
        dur = probe(original_audio)["duration"]
        graph.append(f"{vlabel}tpad=stop_mode=clone:stop_duration={dur:.3f},"
                     f"trim=0:{dur:.3f},setpts=PTS-STARTPTS[vfinal]")
        src_codec = probe(original_audio).get("audio_codec")
        acodec = ["-c:a", "copy"] if src_codec == "aac" else ["-c:a", "aac", "-b:a", "256k"]
        run([*inputs, "-filter_complex", ";".join(graph), "-map", "[vfinal]",
             "-map", f"{idx}:a", *_enc_video(fps), *acodec, "-t", f"{dur:.3f}",
             "-movflags", "+faststart", str(out)])
        return out
    alabel = "[0:a]"
    if music:
        inputs += ["-stream_loop", "-1", "-i", str(music)]
        graph.append(f"[{idx}:a]volume={music_volume},aresample=48000[mus];"
                     f"[0:a][mus]amix=inputs=2:duration=first:normalize=0[amixed]")
        alabel = "[amixed]"
        idx += 1
    graph.append(f"{alabel}anull[afinal]")
    args = [*inputs, "-filter_complex", ";".join(graph), "-map", vlabel, "-map", "[afinal]",
            *_enc_video(fps), *_ENC_AUDIO, "-movflags", "+faststart"]
    if target_duration:
        args += ["-t", f"{target_duration:.3f}"]
    run([*args, str(out)])
    return out


def extract_audio(video: Path, out: Path) -> Path:
    run(["-i", str(video), "-vn", *_ENC_AUDIO, str(out)])
    return out


def thumbnail(video: Path, out: Path, at: float = 0.5) -> Path:
    run(["-ss", f"{at:.2f}", "-i", str(video), "-frames:v", "1", "-q:v", "3", str(out)])
    return out


def mux_audio(video: Path, audio: Path, out: Path, offset_ms: int = 0) -> Path:
    """Replace a clip's audio with `audio` (optionally shifted), keeping video length."""
    shift = offset_ms / 1000.0
    args = ["-i", str(video)]
    if shift >= 0:
        args += ["-itsoffset", f"{shift:.3f}", "-i", str(audio)]
    else:
        args += ["-ss", f"{-shift:.3f}", "-i", str(audio)]
    dur = probe(video)["duration"]
    run([*args, "-map", "0:v", "-map", "1:a", "-c:v", "copy", *_ENC_AUDIO,
         "-af", f"apad,atrim=0:{dur:.3f}", "-t", f"{dur:.3f}", str(out)])
    return out


def generate_demo_music(duration: float, out: Path) -> Path:
    """DEMO background bed: a quiet sine pad. Replace with licensed music in production."""
    run(["-f", "lavfi", "-i",
         f"aevalsrc='0.05*sin(2*PI*110*t)+0.04*sin(2*PI*164.8*t)+0.03*sin(2*PI*220*t)':"
         f"s=48000:d={duration:.2f}", "-ac", "2", "-c:a", "aac", "-b:a", "128k", str(out)])
    return out


def render_plan(plan: dict[str, Any], out: Path) -> Path:
    """Render a full timeline plan. Plan keys: width, height, fps, clips[], transition,
    transition_duration, music, music_volume, subtitles[], burn_subtitles, watermark_text,
    logo, original_audio, target_duration, srt_out."""
    w, h, fps = plan["width"], plan["height"], plan["fps"]
    td = float(plan.get("transition_duration", 0.5))
    transition = plan.get("transition", "fade")
    clips: list[ClipSpec] = plan["clips"]
    if not clips:
        raise RenderError("nothing to render")
    if len(clips) == 1:
        transition = "none"
    tmp = Path(tempfile.mkdtemp(prefix="render_", dir=_work_dir()))
    try:
        normalized, durations = [], []
        for i, c in enumerate(clips):
            last = i == len(clips) - 1
            pad_to = c.duration + (0 if last or transition == "none" else td)
            normalized.append(normalize_clip(c, w, h, fps, tmp / f"n{i:03d}.mp4", pad_to))
            durations.append(c.duration)
        joined = join_clips(normalized, durations, transition, td, fps, tmp / "joined.mp4")
        srt = None
        if plan.get("subtitles"):
            srt = write_srt(plan["subtitles"], Path(plan.get("srt_out") or tmp / "subs.srt"))
        finalize(joined, out, fps=fps, w=w, h=h, music=plan.get("music"),
                 music_volume=plan.get("music_volume", 0.15), srt=srt,
                 burn_subtitles=plan.get("burn_subtitles", False),
                 watermark_text=plan.get("watermark_text"), logo=plan.get("logo"),
                 original_audio=plan.get("original_audio"),
                 target_duration=plan.get("target_duration"))
        return out
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


def _work_dir() -> str:
    d = Path(get_settings().work_dir)
    d.mkdir(parents=True, exist_ok=True)
    return str(d)
