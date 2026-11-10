import importlib.util
import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import threading
import unittest

spec=importlib.util.spec_from_file_location('api_client',Path(__file__).parents[1]/'scripts/ai_api_client.py')
module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module)
Client=module.Client


class ClientTests(unittest.TestCase):
    def setUp(self):
        self.receipts=[];self.auth=[];owner=self
        class Handler(BaseHTTPRequestHandler):
            def log_message(self,*args):pass
            def do_GET(self):self.reply()
            def do_POST(self):
                body=json.loads(self.rfile.read(int(self.headers.get('Content-Length',0))) or b'{}')
                if self.path.endswith('/receipts'):owner.receipts.append(body)
                self.reply()
            def reply(self):
                owner.auth.append(self.headers.get('Authorization'))
                done=self.path.endswith('/receipts')
                value={'requestId':'request','state':'COMPLETED' if done else 'DELIVERY_PENDING','deliveryId':'delivery',
                       'result':{'status':'ANSWERED','text':'합성 답변'},'questionCharge':'CHARGED' if done else 'PENDING'}
                self.send_response(200 if done or self.command=='GET' else 202);self.end_headers()
                self.wfile.write(json.dumps(value).encode())
        self.server=ThreadingHTTPServer(('127.0.0.1',0),Handler)
        self.thread=threading.Thread(target=self.server.serve_forever,daemon=True);self.thread.start()
        self.addCleanup(self.stop)
        self.url='http://127.0.0.1:'+str(self.server.server_port)
    def stop(self):self.server.shutdown();self.server.server_close();self.thread.join()
    def test_no_receipt_without_explicit_choice(self):
        status,view=Client(self.url,'synthetic-token').ask({'question':'합성 질문'})
        self.assertEqual(status,202);self.assertEqual(view['questionCharge'],'PENDING');self.assertEqual(self.receipts,[])
    def test_explicit_receipt_uses_issued_delivery_id(self):
        status,view=Client(self.url,'synthetic-token').ask({'question':'합성 질문'},acknowledge=True)
        self.assertEqual(status,200);self.assertEqual(view['questionCharge'],'CHARGED')
        self.assertEqual(self.receipts,[{'deliveryId':'delivery'}]);self.assertEqual(set(self.auth),{'Bearer synthetic-token'})
    def test_remote_http_and_credentials_in_url_are_rejected(self):
        for url in ['http://example.org','https://user:secret@example.org','https://example.org?token=secret']:
            with self.assertRaises(ValueError):Client(url,'synthetic-token')
