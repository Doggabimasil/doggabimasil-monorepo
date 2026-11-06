#!/usr/bin/env python3
"""Explicit development client: read a question request from stdin, never a token argument."""
import argparse
import json
import os
import sys
import time
from urllib.parse import urlparse
import urllib.request
import urllib.error


class Client:
    def __init__(self, base_url, token):
        parsed = urlparse(base_url)
        if parsed.scheme not in ('https', 'http') or not parsed.hostname or parsed.username or parsed.password or parsed.query or parsed.fragment:
            raise ValueError('Invalid base URL')
        if parsed.scheme == 'http' and parsed.hostname not in ('127.0.0.1', '::1', 'localhost'):
            raise ValueError('Use HTTPS except for loopback development')
        if not token or any(c.isspace() for c in token):
            raise ValueError('Missing or invalid token environment value')
        self.base = base_url.rstrip('/') + '/api/v1/ai'
        self.token = token
        # No proxy or redirects carrying an Authorization header to another origin.
        class NoRedirect(urllib.request.HTTPRedirectHandler):
            def redirect_request(self, *args, **kwargs):return None
        self.opener = urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect())

    def call(self, method, path, body=None, timeout=3):
        data = json.dumps(body).encode() if body is not None else None
        if method == 'POST' and body is None:data=b''
        request = urllib.request.Request(self.base + path, data=data, method=method,
            headers={'Authorization': 'Bearer ' + self.token, 'Content-Type': 'application/json'})
        try:
            with self.opener.open(request, timeout=timeout) as response:
                return response.status, json.loads(response.read(131073))
        except urllib.error.HTTPError as response:
            try:return response.code, json.loads(response.read(131073))
            finally:response.close()

    def ask(self, request, acknowledge=False, limit=15):
        started = time.monotonic()
        status, view = self.call('POST', '/questions', request, timeout=min(3, limit))
        if status != 202:return status, view
        identity = view['requestId']
        while view['state'] == 'PROCESSING':
            remaining = limit - (time.monotonic() - started)
            if remaining <= 0:
                # Do not display or acknowledge an answer received after the client deadline.
                return 408, {'requestId': identity, 'error': {'code': 'CLIENT_DEADLINE_EXCEEDED'}}
            time.sleep(min(.1,remaining))
            remaining = limit - (time.monotonic() - started)
            if remaining <= 0:continue
            status, view = self.call('GET', '/questions/' + identity, timeout=min(3, remaining))
            if status != 200:return status, view
        if time.monotonic() - started >= limit:
            return 408, {'requestId': identity, 'error': {'code': 'CLIENT_DEADLINE_EXCEEDED'}}
        if acknowledge and view['state'] == 'DELIVERY_PENDING':
            return self.call('POST', '/questions/' + identity + '/receipts',
                             {'deliveryId': view['deliveryId']},
                             timeout=min(3, max(.01, limit - (time.monotonic()-started))))
        return status, view


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--base-url', required=True)
    parser.add_argument('--token-env', default='AI_API_TOKEN')
    parser.add_argument('--acknowledge', action='store_true', help='Explicitly simulate app display-ready receipt; may charge one question')
    args = parser.parse_args()
    try:
        raw = sys.stdin.buffer.read(16385)
        if len(raw)>16384:raise ValueError('Body exceeds 16KiB')
        request = json.loads(raw)
        client = Client(args.base_url, os.environ.get(args.token_env,''))
        status, view = client.ask(request, acknowledge=args.acknowledge)
        print(json.dumps({'httpStatus':status,'response':view},ensure_ascii=False))
        return 0 if status in (200,202) else 1
    except (OSError,ValueError,KeyError,TypeError):
        print(json.dumps({'error':{'code':'CLIENT_CONNECTION_OR_INPUT_FAILED'},
                          'message':'Reuse clientRequestId to recover an uncertain request; do not blindly create another.'}))
        return 1


if __name__ == '__main__':
    raise SystemExit(main())
