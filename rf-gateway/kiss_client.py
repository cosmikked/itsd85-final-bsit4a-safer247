"""Resilient KISS TCP client wrapping `pyham_kiss` with auto-reconnect.

Includes fixes for three known `pyham_kiss 1.0.0` issues:
  1. 100% CPU spin on clean TCP EOF (`recv()` returning `b""`).
  2. Non-Exception `KissException` crash on non-DATA KISS frames.
  3. Operator precedence bug in KISS port bitmask (`(first_byte & 0xF0) >> 4`).
"""

from __future__ import annotations

import logging
import threading
from collections.abc import Callable

import kiss

logger = logging.getLogger(__name__)

FrameCallback = Callable[[bytes], None]
StatusCallback = Callable[[str], None]


class _SafeKissConnection(kiss.Connection):
    """Subclass of `pyham_kiss.Connection` fixing EOF spin, port mask, and non-DATA frames."""

    def __init__(
        self,
        callback: Callable[[int, bytearray], None],
        on_disconnect: Callable[[], None],
    ) -> None:
        super().__init__(callback)
        self._on_disconnect = on_disconnect

    def _frame_received(self, data: bytearray) -> None:
        """Decode one KISS frame between FEND delimiters and emit DATA frames only."""
        if not data:
            return
        first_byte = data[0]
        # High nibble is KISS port (channel), low nibble is KISS command (0 = DATA).
        port = (first_byte & 0xF0) >> 4
        command = first_byte & 0x0F
        if command != 0:
            # Safely ignore non-DATA frames instead of triggering broken KissException.
            logger.debug("Ignoring non-DATA KISS frame (command=0x%02X)", command)
            return
        self._client_callback(port, kiss._decode_special(data[1:]))

    def _receive_data(self) -> None:
        """Read TCP stream until FEND boundaries, stopping cleanly on socket EOF."""
        buffer = bytearray()
        try:
            while self._receiver and self._receiver.active:
                data = self._sock.recv(4096)
                if not data:
                    # Remote closed TCP cleanly — break out instead of spinning at 100% CPU.
                    break
                buffer += data
                while True:
                    fend = buffer.find(kiss.FEND)
                    if fend < 0:
                        break
                    if fend > 0:
                        self._frame_received(buffer[:fend])
                    buffer = buffer[fend + 1 :]
        except OSError:
            pass
        finally:
            if self._receiver:
                self._receiver.active = False
            self._on_disconnect()


class KissClient:
    """Thread-safe KISS TCP client with startup retry and automatic reconnect."""

    def __init__(
        self,
        host: str,
        port: int,
        channel: int,
        on_frame: FrameCallback,
        on_status: StatusCallback | None = None,
    ) -> None:
        self.host = host
        self.port = port
        self.channel = channel
        self._on_frame = on_frame
        self._on_status = on_status

        self._conn: _SafeKissConnection | None = None
        self._send_lock = threading.Lock()
        self._stop_event = threading.Event()
        self._disconnected_event = threading.Event()
        self._manager_thread: threading.Thread | None = None
        self._status = "disconnected"

    @property
    def status(self) -> str:
        """Return current KISS link state: 'connecting', 'connected', or 'disconnected'."""
        return self._status

    def _set_status(self, new_status: str) -> None:
        """Update connection state and notify any registered status callback."""
        if new_status == self._status:
            return
        self._status = new_status
        logger.info("KISS status -> %s (%s:%d)", new_status, self.host, self.port)
        if self._on_status is not None:
            try:
                self._on_status(new_status)
            except Exception:
                logger.exception("KISS status callback failed")

    def _handle_kiss_frame(self, kiss_port: int, data: bytearray) -> None:
        """Forward frames matching our configured channel to `on_frame`."""
        if kiss_port != self.channel:
            return
        try:
            self._on_frame(bytes(data))
        except Exception:
            logger.exception("Error inside incoming KISS frame callback")

    def _handle_disconnect(self) -> None:
        """Wake up the manager loop when the underlying TCP socket drops."""
        self._disconnected_event.set()

    def start(self) -> None:
        """Start the background connection manager thread."""
        if self._manager_thread is not None and self._manager_thread.is_alive():
            return
        self._stop_event.clear()
        self._manager_thread = threading.Thread(
            target=self._connection_loop,
            name="kiss-manager",
            daemon=True,
        )
        self._manager_thread.start()

    def _connection_loop(self) -> None:
        """Retry connecting to Direwolf KISS TCP with exponential backoff until stopped."""
        backoff = 0.5
        while not self._stop_event.is_set():
            self._set_status("connecting")
            conn = _SafeKissConnection(
                callback=self._handle_kiss_frame,
                on_disconnect=self._handle_disconnect,
            )
            self._disconnected_event.clear()
            try:
                conn.connect_to_server(self.host, self.port)
            except OSError:
                # Direwolf may still be booting; wait briefly and retry.
                self._set_status("disconnected")
                self._stop_event.wait(backoff)
                backoff = min(backoff * 2, 5.0)
                continue

            self._conn = conn
            backoff = 0.5
            self._set_status("connected")

            # Wait cleanly until either stop() is called or Direwolf drops TCP.
            while not self._stop_event.is_set() and not self._disconnected_event.is_set():
                self._disconnected_event.wait(timeout=0.5)

            self._conn = None
            try:
                conn.disconnect_from_server()
            except Exception:
                pass
            self._set_status("disconnected")

            if not self._stop_event.is_set():
                self._stop_event.wait(1.0)

    def send_ax25(self, raw_ax25: bytes) -> None:
        """Send a raw AX.25 frame to Direwolf over KISS TCP."""
        with self._send_lock:
            conn = self._conn
            if conn is None or self._status != "connected":
                raise RuntimeError("KISS TNC is not connected.")
            conn.send_data(raw_ax25, port=self.channel)

    def stop(self) -> None:
        """Close the active KISS socket and stop the background manager thread."""
        self._stop_event.set()
        self._disconnected_event.set()
        conn = self._conn
        self._conn = None
        if conn is not None:
            try:
                conn.disconnect_from_server()
            except Exception:
                pass
        if self._manager_thread is not None:
            self._manager_thread.join(timeout=3.0)
            self._manager_thread = None
        self._set_status("disconnected")
