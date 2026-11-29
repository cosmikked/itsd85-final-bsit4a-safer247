"""Phase 1 (Increment 1.2) unit tests: pure-Python Bell 202 AFSK modulator & WAV helpers."""

from __future__ import annotations

import io
import struct
import wave

import pytest
from afsk import (
    DEFAULT_AMPLITUDE,
    SAMPLE_RATE_HZ,
    append_fcs,
    build_hdlc_bits,
    crc_ccitt,
    encode_ax25_to_wav,
    modulate_afsk_pcm16,
    pcm16_to_wav,
    wav_to_pcm16,
)

# Minimal synthetic AX.25 UI frame (APRS<-S247, UI 0x03, PID 0xF0, info ":ALL      :TEST")
SAMPLE_AX25 = (
    b"\x82\xa0\xa4\xa6\x40\x40\xe0"  # dst: APRS (command_response=True -> 0xE0)
    b"\xa6\x64\x68\x6e\x40\x40\x61"  # src: S247 (last address -> LSB=1)
    b"\x03\xf0"  # Control=UI, PID=0xF0
    b":ALL      :TEST"
)


def test_crc_ccitt_known_vector_and_fcs_residue() -> None:
    # Standard CRC-16/X-25 check value for ASCII "123456789" is 0x906E.
    assert crc_ccitt(b"123456789") == 0x906E

    # Appending FCS and recomputing raw CRC (before final XOR) must yield 0xF0B8
    # (exact check used inside javAX25 Packet.java: AX25_CRC_CORRECT = 0xF0B8).
    with_fcs = append_fcs(SAMPLE_AX25)
    assert len(with_fcs) == len(SAMPLE_AX25) + 2
    assert (crc_ccitt(with_fcs) ^ 0xFFFF) == 0xF0B8


def test_hdlc_bit_stuffing_prevents_six_ones_in_payload() -> None:
    # Payload of 0xFF bytes has runs of 1s that MUST be bit-stuffed after every five 1s.
    bits = build_hdlc_bits(b"\xff\xff", txdelay_ms=0, txtail_ms=0)

    # First 8 bits = opening 0x7E flag (01111110); last 16 bits = 2 closing 0x7E flags.
    assert bits[:8] == [0, 1, 1, 1, 1, 1, 1, 0]
    assert bits[-16:] == [0, 1, 1, 1, 1, 1, 1, 0] * 2

    # Inside the stuffed payload+FCS slice, six consecutive `1` bits must NEVER appear.
    payload_bits = bits[8:-16]
    bit_str = "".join(str(b) for b in payload_bits)
    assert "111111" not in bit_str


def test_encode_ax25_to_wav_format_duration_and_amplitude() -> None:
    wav_bytes = encode_ax25_to_wav(SAMPLE_AX25, txdelay_ms=600, txtail_ms=50)

    # Verify standard 48 kHz mono 16-bit WAV header.
    with wave.open(io.BytesIO(wav_bytes), "rb") as wav:
        assert wav.getnchannels() == 1
        assert wav.getsampwidth() == 2
        assert wav.getframerate() == SAMPLE_RATE_HZ
        num_frames = wav.getnframes()

    # Expected duration: ~0.60 s TXDELAY + ~0.22 s frame + ~0.05 s TXTAIL (~0.85..1.05 s).
    duration_s = num_frames / SAMPLE_RATE_HZ
    assert 0.80 <= duration_s <= 1.10

    # Verify extracted PCM matches WAV and stays cleanly below clipping.
    pcm_bytes, rate = wav_to_pcm16(wav_bytes)
    assert rate == SAMPLE_RATE_HZ
    samples = struct.unpack(f"<{len(pcm_bytes) // 2}h", pcm_bytes)
    peak = max(abs(s) for s in samples)
    expected_peak = int(32_767 * DEFAULT_AMPLITUDE)
    assert expected_peak - 50 <= peak <= expected_peak + 1


def test_validation_guards() -> None:
    with pytest.raises(ValueError, match="must not be empty"):
        build_hdlc_bits(b"")

    with pytest.raises(ValueError, match="exceeds max"):
        build_hdlc_bits(b"A" * 329)

    with pytest.raises(ValueError, match="amplitude"):
        modulate_afsk_pcm16(SAMPLE_AX25, amplitude=1.5)

    with pytest.raises(ValueError, match="even"):
        pcm16_to_wav(b"\x00\x01\x02")

    with pytest.raises(ValueError, match="Invalid WAV"):
        wav_to_pcm16(b"not a wav file")
