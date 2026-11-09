"""Fixed, content-free transport phases; no exception messages, URLs or credentials."""
import contextlib
import http.client
import socket
import ssl
import time


class ConnectTimeout(ConnectionError):
    """Connection budget exhausted before the global request deadline."""


def failure_kind(error):
    if isinstance(error, socket.gaierror):
        return 'dns'
    if isinstance(error, ssl.SSLCertVerificationError):
        return 'certificate'
    if isinstance(error, ssl.SSLError):
        return 'tls'
    if isinstance(error, (TimeoutError, ConnectTimeout)):
        return 'timeout'
    if isinstance(error, ConnectionRefusedError):
        return 'refused'
    if isinstance(error, http.client.RemoteDisconnected):
        return 'disconnected'
    if isinstance(error, ConnectionResetError):
        return 'reset'
    if isinstance(error, http.client.HTTPException):
        return 'http_protocol'
    if isinstance(error, OSError):
        return 'io'
    return 'invalid_response'


@contextlib.contextmanager
def phase(event, name):
    started = time.monotonic()
    try:
        yield
    except (OSError, http.client.HTTPException, ValueError) as error:
        event['failurePhase'] = name
        event['failureKind'] = failure_kind(error)
        raise
    finally:
        timings = event.setdefault('phaseTimings', {})
        timings[name] = timings.get(name, 0) + round((time.monotonic() - started) * 1000)
