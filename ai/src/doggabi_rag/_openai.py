"""Opt-in Responses transport. Existing grounding and public protocol remain unchanged."""
import http.client
import json
import ssl
import time
import os
from ._transport import phase

MODEL = 'gpt-6-luna'
MAX_RESPONSE_BYTES = 1024 * 1024
_connection = None


def selected_model():
    value = os.environ.get('RAG_OPENAI_MODEL', MODEL)
    if value not in ('gpt-6-luna', 'gpt-6-sol'):
        raise ValueError('Unsupported OpenAI generation model')
    return value


def selected_reasoning():
    value = os.environ.get('RAG_OPENAI_REASONING', 'none')
    if value not in ('none', 'low') or (value == 'low' and selected_model() != 'gpt-6-sol'):
        raise ValueError('Unsupported OpenAI reasoning configuration')
    return value


def reset():
    global _connection
    if _connection is not None:
        _connection.close()
        _connection = None


def request_body(payload):
    config = payload['generationConfig']
    contents = payload['contents']
    if not isinstance(contents, list) or not contents:
        raise ValueError('Expected bounded generation contents')
    inputs = []
    for message in contents:
        if message.get('role') not in ('user', 'model'):
            raise ValueError('Unsupported generation role')
        inputs.append({'role': 'assistant' if message['role'] == 'model' else 'user',
                       'content': ''.join(p['text'] for p in message['parts'])})
    # This is a wire-format conversion only: preserve instructions, text and schema.
    value = {'model': selected_model(), 'service_tier': 'default', 'store': False, 'stream': False,
             'instructions': ''.join(p['text'] for p in payload['systemInstruction']['parts']),
             'input': inputs, 'reasoning': {'effort': selected_reasoning()}, 'temperature': 0,
             'max_output_tokens': config['maxOutputTokens'],
             'text': {'format': {'type': 'json_schema', 'name': 'rag_output', 'strict': True,
                                 'schema': config['responseJsonSchema']}}}
    if selected_reasoning() != 'none':
        value.pop('temperature')
    body = json.dumps(value, ensure_ascii=False, allow_nan=False, separators=(',', ':')).encode()
    if len(body) > 256 * 1024:
        raise ValueError('Generation payload exceeds transport limit')
    return body


def normalize(data):
    """A refusal, truncation or incomplete response never becomes historical evidence."""
    if not isinstance(data, dict) or data.get('status') != 'completed' or 'error' in data and data['error']:
        raise ValueError('Incomplete generation response')
    output = data.get('output', [])
    if not isinstance(output, list) or any(not isinstance(item, dict) for item in output):
        raise ValueError('Invalid generation output')
    messages = [item for item in output if item.get('type') == 'message']
    if any(item.get('status') != 'completed' or item.get('role', 'assistant') != 'assistant' for item in messages):
        raise ValueError('Incomplete assistant message')
    finals = [item for item in messages if item.get('phase') == 'final_answer']
    if len(finals) == 1 and all(item is finals[0] or item.get('phase') == 'commentary' for item in messages):
        selected = finals[0]
    elif len(messages) == 1 and messages[0].get('phase') is None:
        selected = messages[0]  # Legacy single-message Responses output.
    else:
        raise ValueError('Expected one unambiguous final assistant message')
    parts = selected.get('content')
    if not isinstance(parts, list) or not parts or any(p.get('type') != 'output_text' or not isinstance(p.get('text'), str) for p in parts):
        raise ValueError('No complete structured output')
    text = ''.join(p['text'] for p in parts)
    json.loads(text)  # The existing contract validator additionally checks semantics/IDs.
    usage = data.get('usage', {})
    tokens = usage.get('total_tokens') if isinstance(usage, dict) else None
    return {'candidates': [{'finishReason': 'STOP', 'content': {'parts': [{'text': text}]}}],
            'modelVersion': selected_model(), 'usageMetadata': {'totalTokenCount': tokens}}


def exchange(body, key, deadline, connect, event=None, *, endpoint="/v1/responses"):
    """Reuse TLS only within one worker request, with no retry and a shared deadline."""
    global _connection
    def remaining():
        value = deadline - time.monotonic()
        if value <= 0:
            raise TimeoutError('Generation deadline expired')
        return value
    reused = _connection is not None
    event = {} if event is None else event
    try:
        if _connection is None:
            with phase(event, 'connect'):
                _connection = http.client.HTTPSConnection('api.openai.com', timeout=min(5, remaining()),
                                                        context=ssl.create_default_context())
                connect(_connection, deadline)
        _connection.sock.settimeout(remaining())
        with phase(event, 'send'):
            _connection.request('POST', endpoint, body=body, headers={
                'Content-Type': 'application/json', 'Authorization': 'Bearer ' + key})
        wire = _connection.sock
        wire.settimeout(remaining())
        with phase(event, 'headers'):
            response = _connection.getresponse()
        with phase(event, 'body'):
            declared = response.getheader('Content-Length')
            if declared is not None and (not declared.isdigit() or int(declared) > MAX_RESPONSE_BYTES):
                raise ValueError('Invalid generation response size')
            output = bytearray()
            while not response.isclosed():
                wire.settimeout(remaining())
                part = response.read1(min(65536, MAX_RESPONSE_BYTES + 1 - len(output)))
                if not part:
                    break
                output.extend(part)
                if len(output) > MAX_RESPONSE_BYTES:
                    raise ValueError('Generation response exceeds transport limit')
            if declared is not None and len(output) != int(declared):
                raise ValueError('Incomplete generation body')
        remaining()
        if response.will_close:
            reset()
        return response.status, bytes(output), reused
    except BaseException:
        reset()
        raise


EMBED_MODEL = "text-embedding-3-small"

def embedding_body(text):
    if not isinstance(text, str) or not text.strip():
        raise ValueError("Expected nonempty embedding text")
    body = json.dumps({"model": EMBED_MODEL, "input": text, "dimensions": 768,
                       "encoding_format": "float"}, ensure_ascii=False, allow_nan=False).encode()
    if len(body) > 256 * 1024:
        raise ValueError("Embedding payload exceeds transport limit")
    return body

def normalize_embedding(data):
    from ._index import pack_vector
    if not isinstance(data, dict) or data.get("model") != EMBED_MODEL:
        raise ValueError("Unexpected embedding model")
    rows = data.get("data")
    if not isinstance(rows, list) or len(rows) != 1 or not isinstance(rows[0], dict) or rows[0].get("index") != 0:
        raise ValueError("Expected one embedding")
    values = rows[0].get("embedding")
    pack_vector(values)
    usage = data.get("usage", {})
    return {"embedding": {"values": values}, "modelVersion": EMBED_MODEL,
            "usageMetadata": {"totalTokenCount": usage.get("total_tokens") if isinstance(usage, dict) else None}}
