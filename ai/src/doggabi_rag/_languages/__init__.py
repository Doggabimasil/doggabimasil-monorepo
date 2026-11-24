"""Answer languages other than Korean.

Korean is the language the pipeline works in and needs no pack. Every other answer language is one
module here that defines a LanguagePack. To add a language:

1. Copy en.py (words separated by spaces) or zh_cn.py (no spaces between words) to <language>.py and
   translate its tables: the voice guides, the persona's fixed lines, the aliases and the entity keys.
2. Draft <language>_glossary.py: the rendering of each term in _lang_glossary.TERMS that has an
   established form in that language. A term left out is written in romanized form.
3. Add the pack to PACKS below.
4. Run the tests (tests/test_language_edge.py checks every registered pack) and the evaluation in
   QUALITY.md before the language is offered.

The server and the app keep their own list of the same codes (ai/INTEGRATION.md).
"""

from . import en, zh_cn
from ._pack import EdgeError, LanguagePack

PACKS = {pack.code: pack for pack in (en.PACK, zh_cn.PACK)}
CODES = tuple(PACKS)
# Its glossary also gives the romanized form another language falls back to for a name it has not verified.
ROMANIZED = en.PACK


def get(code):
    try:
        return PACKS[code]
    except KeyError:
        raise ValueError("Unsupported answer language") from None
