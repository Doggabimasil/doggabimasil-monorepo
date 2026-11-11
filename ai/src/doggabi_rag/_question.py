"""Conservative clarification for a standalone reference without supported context."""
import re

# Only standalone, unbound person references; actual recent context is rejected upstream.
UNBOUND_PERSON = re.compile(
    r"^(?:그|저|이)\s*(?:사람|분|인물)(?:은|는|이|가|도|의)?\s*"
    r"(?:언제|왜|어디|어느|어떻게|얼마|몇|무슨|어떤|누구|죽|사망|태어|결혼|혼인|아들|딸|남편|부인|업적|이름|생일|생애)"
)

def clarification(question, prompt_version):
    normalized = " ".join(question.split()) if isinstance(question, str) else ""
    if not 1 <= len(normalized) <= 500 or not UNBOUND_PERSON.match(normalized):
        return None
    return {
        "state": "LOCAL_RESULT_READY", "error": None,
        "retrieval": {"matches": []},
        "result": {"status": "NEEDS_CLARIFICATION", "sentences": [{
            "kind": "limitation",
            "text": "어느 인물을 말씀하시는지 이름을 알려 주시겠사옵니까?",
            "citations": [],
        }]},
        "prompt_version": prompt_version, "elapsed_ms": 0,
    }
