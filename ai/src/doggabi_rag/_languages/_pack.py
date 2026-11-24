"""What one answer language gives the language edge.

The edge (_lang.py) works the same way for every language: it translates the question into Korean,
lets the Korean pipeline answer, and re-voices the verified Korean sentences. Everything that differs
from one language to the next is a LanguagePack: how the language is written and checked, how names
and numbers are recognised in it, the persona voices, the reviewed fixed lines and the glossary.
"""


class EdgeError(ValueError):
    """A translation that cannot be trusted. The request fails; nothing unverified reaches the visitor."""


class LanguagePack:
    code = ""         # the protocol value the app sends and the result returns, such as "en"
    name = ""         # how the prompts name the language
    script_rule = ""  # one prompt line about script and punctuation
    # Sent with a glossary name that has no verified rendering in this language.
    unverified_note = "Its form in this language is not verified: write exactly this romanized form."
    glossary = {}         # Korean term -> reviewed rendering; a term left out is written in romanized form
    aliases = ()          # (another spelling a visitor may use, Korean glossary term)
    entity_keys = {}      # first Korean form of a group in _lang.ENTITIES -> keys that name it in this language
    self_names = {}       # site -> how the persona names themself
    voice = {}            # site -> register guide for the persona
    interpretations = {}  # site -> renderings of the persona-bible lines, in the bible's order
    profile_lines = {}    # site -> renderings of the fixed profile lines, in _lang_voice.PROFILE_LINES order
    shared_lines = {}     # Korean engine line -> rendering

    # --- recognising a name --------------------------------------------------------------------
    def question_text(self, text):
        """A visitor's question prepared for looking up glossary terms and aliases."""
        raise NotImplementedError

    def question_names(self, key, haystack):
        """Whether the prepared question names this key."""
        raise NotImplementedError

    def rendering_text(self, text):
        """A rendered answer prepared for looking up entity keys."""
        raise NotImplementedError

    def rendering_names(self, key, haystack):
        """Whether the prepared rendering names this key."""
        raise NotImplementedError

    def term_keys(self, rendering, hanja):
        """Spellings by which a visitor may name a glossary term, from its rendering and its hanja."""
        raise NotImplementedError

    # --- writing -------------------------------------------------------------------------------
    def tidy(self, text):
        """One rendered sentence with this language's punctuation."""
        raise NotImplementedError

    def check_script(self, text, source):
        """Raise EdgeError unless the sentence is written in this language; source is its Korean sentence."""
        raise NotImplementedError

    # --- numbers -------------------------------------------------------------------------------
    def number_words(self, text):
        """Numbers a text states in words, read conservatively: only words that can mean nothing else."""
        return set()

    def calendar_numbers(self, text):
        """Numbers a text states as a name, such as a month."""
        return set()

    # --- safety --------------------------------------------------------------------------------
    def discloses_crisis(self, question):
        """A visitor's own wish to die or to harm themself, never a question about the persona or history."""
        raise NotImplementedError
