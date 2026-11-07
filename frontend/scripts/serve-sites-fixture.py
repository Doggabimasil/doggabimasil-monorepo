#!/usr/bin/env python3
"""Local frontend contract fixture, NOT the production content API. No database or auth."""
import argparse
import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--port', type=int, default=8091)
parser.add_argument('--mode', choices=['normal', 'empty', 'error', 'malformed'], default='normal')
parser.add_argument('--mode-file', type=Path, help='Read mode from this local file on each request (manual UI checks).')
args = parser.parse_args()
payload = (Path(__file__).resolve().parents[1] / 'app/src/debug/assets/sites-dev-v1.json').read_bytes()

class Handler(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'
    def do_GET(self):
        if self.path != '/api/v1/sites':
            self.send_error(404)
            return
        code, body = 200, payload
        mode = args.mode_file.read_text().strip() if args.mode_file else args.mode
        if mode not in ('normal', 'empty', 'error', 'malformed'):
            self.send_error(500, 'Invalid test mode'); return
        if mode == 'empty':
            body = json.dumps({'schemaVersion': 1, 'contentVersion': 'dev-empty', 'items': []}).encode()
        elif mode == 'error':
            code, body = 503, b'{"error":"TEST_UNAVAILABLE"}'
        elif mode == 'malformed':
            body = b'{"items":"invalid"}'
        self.send_response(code)
        self.send_header('Content-Type', 'application/json; charset=utf-8')
        self.send_header('Content-Length', str(len(body)))
        self.end_headers()
        self.wfile.write(body)

print(f'Frontend fixture only: http://127.0.0.1:{args.port}/api/v1/sites ({args.mode})', flush=True)
ThreadingHTTPServer(('127.0.0.1', args.port), Handler).serve_forever()
