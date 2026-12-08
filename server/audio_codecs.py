"""Small audio helpers for Twilio Media Streams.

Twilio sends and receives 8 kHz G.711 mu-law audio. Gemini Live works well with
linear PCM, so the Twilio bridge converts between the two formats.
"""

from __future__ import annotations

import base64
import struct

_BIAS = 0x84
_CLIP = 32635


def mulaw_to_pcm16(mulaw: bytes) -> bytes:
    out = bytearray()
    for byte in mulaw:
        u_val = (~byte) & 0xFF
        sign = u_val & 0x80
        exponent = (u_val >> 4) & 0x07
        mantissa = u_val & 0x0F
        sample = ((mantissa << 3) + _BIAS) << exponent
        sample -= _BIAS
        if sign:
            sample = -sample
        out.extend(struct.pack("<h", sample))
    return bytes(out)


def pcm16_to_mulaw(pcm: bytes) -> bytes:
    out = bytearray()
    for (sample,) in struct.iter_unpack("<h", pcm[: len(pcm) - (len(pcm) % 2)]):
        out.append(_linear_to_mulaw(sample))
    return bytes(out)


def resample_pcm16_mono(pcm: bytes, source_rate: int, target_rate: int) -> bytes:
    if source_rate == target_rate:
        return pcm
    samples = list(struct.iter_unpack("<h", pcm[: len(pcm) - (len(pcm) % 2)]))
    if not samples:
        return b""

    source_count = len(samples)
    target_count = max(1, int(source_count * target_rate / source_rate))
    out = bytearray()
    for idx in range(target_count):
        source_idx = min(source_count - 1, int(idx * source_rate / target_rate))
        out.extend(struct.pack("<h", samples[source_idx][0]))
    return bytes(out)


def mulaw_b64_to_pcm16(payload: str) -> bytes:
    return mulaw_to_pcm16(base64.b64decode(payload))


def pcm16_to_mulaw_b64(pcm: bytes, *, source_rate: int = 24000) -> str:
    pcm_8k = resample_pcm16_mono(pcm, source_rate=source_rate, target_rate=8000)
    return base64.b64encode(pcm16_to_mulaw(pcm_8k)).decode("ascii")


def _linear_to_mulaw(sample: int) -> int:
    sign = 0x80 if sample < 0 else 0
    if sign:
        sample = -sample
    sample = min(sample, _CLIP) + _BIAS

    exponent = 7
    exp_mask = 0x4000
    while exponent > 0 and not (sample & exp_mask):
        exponent -= 1
        exp_mask >>= 1

    mantissa = (sample >> (exponent + 3)) & 0x0F
    return (~(sign | (exponent << 4) | mantissa)) & 0xFF
