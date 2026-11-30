"""RX Live Direwolf gateway runtime manager (UDP `:7355`, KISS `:8001`, and `atest`)."""

from __future__ import annotations

import logging
import shutil
import socket
import subprocess
import tempfile
import threading
import time
from collections import deque
from pathlib import Path
from typing import Any

from direwolf import DirewolfConfig, DirewolfSupervisor
from frames import DecodedFrame, parse_atest_output, unpack_ax25_frame

logger = logging.getLogger(__name__)

class DirewolfGateway: 
    """Thread-safe facade managing Linux Direwolf, KISS TCP, UDP PCM feed, and `atest`.""" 

    def __init__(
        self, 
        config: DirewolfConfig,
        supervisor: DirewolfSupervisor | None = None,
        kiss_client: Any = None
    ) -> None: 
        self.config = config
        self._supervisor = supervisor or DirewolfSupervisor(config)
        self._kiss = kiss_client
        self._udp_sock: socket.socket | None = None 
        self._udp_target = (config.udp_audio_host, config.udp_audio_port)
        self._running = False
        self._frames_lock = threading.Lock() 
        self._stream_lock = threading.Lock()
        self._received_frames: deque[DecodedFrame] = deque(maxlen=256)

    def start(self) -> None:
        """Boot Direwolf, open the local UDP feeder socket, and connect KISS TCP."""

        if self._running:
            return
        self._running = True 

        # Lazily import KissClient so pure-Python unit tests run without `pyham_kiss`.
        if self._kiss is None:
            from kiss_client import KissClient

            self._kiss = KissClient(
                host=self.config.kiss_host, 
                port=self.config.kiss_port, 
                channel=self.config.kiss_channel, 
                on_frame=self._on_raw_ax25
            )

        # Open a local IPv4 UDP socket to push 48 kHz PCM audio into Direwolf :7355. 
        self._udp_sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM) # use IPv4 and UDP

        # Startup order: Direwolf first (opens :8001), then KISS client connects to it. 
        self._supervisor.start()
        self._kiss.start() 

    def stop(self) -> None: 
        """Shut down KISS, UDP socket, and Direwolf in clean reverse order.""" 

        if not self._running: 
            return 
        self._running = False 

        if self._kiss is not None:
            self._kiss.stop() 

        if self._udp_sock is not None: 
            try: 
                self._udp_sock.close() 
            except OSError: 
                pass 
            self._udp_sock = None 

        self._supervisor.stop() 

    def health(self) -> dict[str, Any]: 
        """Report live Direwolf process and KISS TCP status for `GET /health`.""" 

        dw_running = self._supervisor.is_running
        kiss_status = self._kiss.status if self._kiss is not None else "disconnected" 
        is_ok = dw_running and kiss_status == "connected"

        return {
            "status": "ok" if is_ok else "degraded", 
            "direwolf_running": dw_running, 
            "direwolf_pid": self._supervisor.pid,
            "kiss_status": kiss_status,
            "udp_port": self.config.udp_audio_port,
            "kiss_port": self.config.kiss_port,
        }

    # ================== HELPER FUNCTIONS FOR RX =======================

    def _on_raw_ax25(self, raw_ax25: bytes) -> None: 
        """KISS callback: unpack raw AX.25 bytes and queue valid APRS frames on RX.""" 

        decoded = unpack_ax25_frame(raw_ax25) # DecodedFrame

        if decoded is None: 
            logger.debug("Dropped non-APRS or malformed KISS frame (%d bytes)", len(raw_ax25))
            return 

        with self._frames_lock: 
            self._received_frames.append(decoded)

        logger.info("KISS RX: %s", decoded.tnc2) 

    def _drain_frames(self) -> list[DecodedFrame]: 
        """Pop and return all buffered frames received since the previous drain.""" 
        with self._frames_lock:
            frames = list(self._received_frames)
            self._received_frames.clear()
        return frames 


    def decode_pcm_stream(
        self,
        pcm_bytes: bytes,
        flush_silence_ms: int = 0,
        wait_ms: int = 80
    ) -> list[DecodedFrame]: 
        """Feed 48 kHz mono PCM16 bytes into Direwolf UDP and return newly decoded frames.""" 

        if len(pcm_bytes) % 2 != 0:
            raise ValueError("PCM16 byte length must be even (2 bytes per sample).") 
        if not self._running or self._udp_sock is None: 
            raise RuntimeError("RF gateway is not running.") 

        chunk_bytes = self.config.chunk_samples * 2 # 960 samples * 2B = 1,920 bytes (20 ms)
        payload = pcm_bytes 

        if flush_silence_ms > 0: 
            # Append trailing silence so Direwolf finishes demodulating the end of a clip. 
            silence_samples = int(self.config.sample_rate * (flush_silence_ms / 1000.0)) 
            payload = pcm_bytes + (b"\x00" * (silence_samples * 2)) 

        with self._stream_lock: 
            # Send 20 ms UDP datagrams; pause briefly on large bursts so Linux's UDP 
            # receive buffer (~212 KB default) never drops packets.
            datagrams_sent = 0  
            for offset in range(0, len(payload), chunk_bytes):
                chunk = payload[offset : offset + chunk_bytes] 
                if len(chunk) < chunk_bytes: 
                    chunk = chunk + (b"\x00" * (chunk_bytes - len(chunk))) 
                self._udp_sock.sendto(chunk, self._udp_target) 
                datagrams_sent += 1  
                if datagrams_sent % 25 == 0: 
                    time.sleep(0.005) 

            # Give Direwolf a brief window to finish DSP and emit over KISS TCP :8001. 
            if wait_ms > 0:
                time.sleep(wait_ms / 1000.0) 
            return self._drain_frames()

    def decode_wav_atest(self, wav_bytes: bytes, timeout_s: float = 10.0) -> list[DecodedFrame]:
        """Decode a complete WAV file immediately using Direwolf's isolated `atest` CLI."""
        atest_exe = shutil.which(self.config.atest_bin)
        if atest_exe is None:
            raise RuntimeError(f"Direwolf `atest` binary not found: {self.config.atest_bin}")

        # Write to a private temp directory that is automatically deleted on exit.
        with tempfile.TemporaryDirectory(prefix="safer247-atest-") as tmpdir:
            wav_path = Path(tmpdir) / "input.wav"
            wav_path.write_bytes(wav_bytes)
            proc = subprocess.run(
                [atest_exe, "-B", "1200", str(wav_path)],
                capture_output=True,
                text=True,
                timeout=timeout_s,
                check=False,
            )

        combined_output = f"{proc.stdout}\n{proc.stderr}"
        return parse_atest_output(combined_output)