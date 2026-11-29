"""Pure-Python Bell 202 (1200-baud) AFSK modulator and WAV helpers for SAFER 247.

Converts raw AX.25 UI frame bytes (from `backend/app/radio/aprs_tx.py`) into a
48 kHz mono signed 16-bit PCM (`.wav`) audio stream compatible with both Linux
Direwolf and the Android `javAX25` demodulator.
"""

from __future__ import annotations

import io
import math
import struct
import wave

SAMPLE_RATE_HZ = 48_000
BAUD_RATE = 1_200
MARK_FREQ_HZ = 1_200.0  # Bell 202 Mark tone
SPACE_FREQ_HZ = 2_200.0  # Bell 202 Space tone
HDLC_FLAG = 0x7E  # 01111110 frame delimiter (never bit-stuffed)
MAX_AX25_BYTES_WITHOUT_FCS = 328  # 330 max AX.25 frame minus 2-byte FCS
DEFAULT_TXDELAY_MS = 600  # Matches Android AfskConfig.TX_DELAY_UNITS = 60 (600 ms)
DEFAULT_TXTAIL_MS = 50  # Matches Android AfskConfig.TX_TAIL_UNITS = 5 (50 ms)
DEFAULT_AMPLITUDE = 0.70  # Leaves headroom below clipping (~70% full scale)


def crc_ccitt(data: bytes) -> int:
    """Compute the 16-bit AX.25 FCS (CRC-16/X-25 / ISO 3309 HDLC checksum)."""
    # AX.25 starts the shift register at 0xFFFF and uses the bit-reflected
    # polynomial 0x8408 (reflection of 0x1021) for LSB-first transmission.
    crc = 0xFFFF
    for byte in data:
        crc ^= byte
        for _ in range(8):
            if crc & 1:
                crc = (crc >> 1) ^ 0x8408
            else:
                crc >>= 1
    # Final bitwise inversion matches javAX25 Packet.java and Direwolf.
    return crc ^ 0xFFFF


def append_fcs(ax25_without_fcs: bytes) -> bytes:
    """Append the 2-byte little-endian AX.25 FCS to a raw AX.25 frame."""
    fcs = crc_ccitt(ax25_without_fcs)
    # AX.25 transmits the low byte of the FCS first (`<H` = unsigned 16-bit LE).
    return ax25_without_fcs + struct.pack("<H", fcs)


def _byte_to_lsb_bits(byte: int) -> list[int]:
    """Unpack one byte into 8 bits ordered least-significant bit first."""
    return [(byte >> shift) & 1 for shift in range(8)]


def build_hdlc_bits(
    ax25_without_fcs: bytes,
    txdelay_ms: int = DEFAULT_TXDELAY_MS,
    txtail_ms: int = DEFAULT_TXTAIL_MS,
) -> list[int]:
    """Wrap raw AX.25 bytes with FCS, HDLC bit-stuffing, and 0x7E flags."""
    if not ax25_without_fcs:
        raise ValueError("AX.25 frame must not be empty.")
    if len(ax25_without_fcs) > MAX_AX25_BYTES_WITHOUT_FCS:
        raise ValueError(
            f"AX.25 frame exceeds max {MAX_AX25_BYTES_WITHOUT_FCS} bytes without FCS."
        )
    if txdelay_ms < 0 or txtail_ms < 0:
        raise ValueError("txdelay_ms and txtail_ms must be >= 0.")

    # At 1200 baud, one 8-bit 0x7E flag takes 8/1200 s (~6.67 ms = 150 flags/sec).
    preamble_flags = max(1, math.ceil((txdelay_ms / 1000.0) * (BAUD_RATE / 8.0)))
    trailer_flags = max(2, math.ceil((txtail_ms / 1000.0) * (BAUD_RATE / 8.0)))

    flag_bits = _byte_to_lsb_bits(HDLC_FLAG)
    bits: list[int] = []

    # 1. Preamble: raw 0x7E flags (NO bit-stuffing) so radio VOX and receiver clock lock.
    for _ in range(preamble_flags):
        bits.extend(flag_bits)

    # 2. Frame payload + 2-byte FCS: transmitted LSB-first with HDLC bit-stuffing.
    # Whenever five consecutive `1` bits appear in data, insert a `0` bit so real
    # payload bytes can never accidentally look like the 0x7E (six 1s) flag.
    frame_with_fcs = append_fcs(ax25_without_fcs)
    consecutive_ones = 0
    for byte in frame_with_fcs:
        for bit in _byte_to_lsb_bits(byte):
            bits.append(bit)
            if bit == 1:
                consecutive_ones += 1
                if consecutive_ones == 5:
                    bits.append(0)  # Stuffed zero bit
                    consecutive_ones = 0
            else:
                consecutive_ones = 0

    # 3. Trailer: closing 0x7E flags (NO bit-stuffing) to mark end-of-frame cleanly.
    for _ in range(trailer_flags):
        bits.extend(flag_bits)

    return bits


def modulate_afsk_pcm16(
    ax25_without_fcs: bytes,
    sample_rate: int = SAMPLE_RATE_HZ,
    txdelay_ms: int = DEFAULT_TXDELAY_MS,
    txtail_ms: int = DEFAULT_TXTAIL_MS,
    amplitude: float = DEFAULT_AMPLITUDE,
) -> bytes:
    """Modulate raw AX.25 bytes into Bell 202 AFSK 16-bit mono PCM bytes."""
    if sample_rate <= 0:
        raise ValueError("sample_rate must be positive.")
    if not (0.0 < amplitude <= 1.0):
        raise ValueError("amplitude must be in (0.0, 1.0].")

    bits = build_hdlc_bits(
        ax25_without_fcs=ax25_without_fcs,
        txdelay_ms=txdelay_ms,
        txtail_ms=txtail_ms,
    )

    two_pi = 2.0 * math.pi
    phase_inc_mark = two_pi * MARK_FREQ_HZ / sample_rate
    phase_inc_space = two_pi * SPACE_FREQ_HZ / sample_rate
    # At 48,000 Hz and 1,200 baud, each bit is exactly 40.0 audio samples.
    samples_per_bit = sample_rate / BAUD_RATE
    scale = int(32_767 * amplitude)

    # NRZI state: a `0` bit flips between Mark (1200 Hz) and Space (2200 Hz);
    # a `1` bit keeps the current tone. Keeping `phase` continuous across bit
    # transitions prevents audible clicks and distortion.
    using_mark = True
    phase = 0.0
    sample_budget = 0.0
    samples: list[int] = []

    for bit in bits:
        if bit == 0:
            using_mark = not using_mark

        phase_inc = phase_inc_mark if using_mark else phase_inc_space
        sample_budget += samples_per_bit
        count = int(sample_budget)
        sample_budget -= count

        for _ in range(count):
            samples.append(int(round(math.sin(phase) * scale)))
            phase += phase_inc
            if phase >= two_pi:
                phase -= two_pi

    # Pack all signed 16-bit little-endian samples in one fast struct call.
    return struct.pack(f"<{len(samples)}h", *samples)


def pcm16_to_wav(pcm_bytes: bytes, sample_rate: int = SAMPLE_RATE_HZ) -> bytes:
    """Wrap raw 16-bit mono PCM bytes in a standard RIFF WAV container."""
    if len(pcm_bytes) % 2 != 0:
        raise ValueError("PCM16 byte length must be even (2 bytes per sample).")

    buf = io.BytesIO()
    with wave.open(buf, "wb") as wav:
        wav.setnchannels(1)  # Mono
        wav.setsampwidth(2)  # 16-bit signed PCM (2 bytes per sample)
        wav.setframerate(sample_rate)
        wav.writeframes(pcm_bytes)
    return buf.getvalue()


def wav_to_pcm16(wav_bytes: bytes) -> tuple[bytes, int]:
    """Extract raw mono PCM16 bytes and sample rate from a WAV file."""
    try:
        with wave.open(io.BytesIO(wav_bytes), "rb") as wav:
            channels = wav.getnchannels()
            sample_width = wav.getsampwidth()
            sample_rate = wav.getframerate()
            pcm_bytes = wav.readframes(wav.getnframes())
    except wave.Error as exc:
        raise ValueError(f"Invalid WAV audio: {exc}") from exc

    if channels != 1:
        raise ValueError(f"Expected mono WAV (1 channel), got {channels}.")
    if sample_width != 2:
        raise ValueError(f"Expected 16-bit PCM WAV (2 bytes/sample), got {sample_width}.")
    return pcm_bytes, sample_rate


def encode_ax25_to_wav(
    ax25_without_fcs: bytes,
    sample_rate: int = SAMPLE_RATE_HZ,
    txdelay_ms: int = DEFAULT_TXDELAY_MS,
    txtail_ms: int = DEFAULT_TXTAIL_MS,
    amplitude: float = DEFAULT_AMPLITUDE,
) -> bytes:
    """Convenience helper: raw AX.25 UI bytes -> complete Bell 202 AFSK WAV bytes."""
    pcm = modulate_afsk_pcm16(
        ax25_without_fcs=ax25_without_fcs,
        sample_rate=sample_rate,
        txdelay_ms=txdelay_ms,
        txtail_ms=txtail_ms,
        amplitude=amplitude,
    )
    return pcm16_to_wav(pcm, sample_rate=sample_rate)
