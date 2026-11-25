"""Persona voices and fixed lines of the language edge, read from the language packs.

The Korean pipeline decides what is said; a pack (_languages/) only says how each person sounds in
its language. A pack pairs each Korean persona line with its reviewed rendering: an exact match is
used as is (no model call), and a few pairs teach the register by example. Fixed safety lines keep
the same Korean help numbers in every language, because the visitor is in Korea.
"""

import re

from . import _languages, _persona_bible, _site_profile

# The fixed profile lines a pack renders, in this order, followed by the profile's crisis lines.
PROFILE_LINES = ("idle", "open_unknown", "unknown", "no_match", "out_of_scope", "partial_none")
# Register examples shown to the model: (interpretation index per site) chosen for range, not topic.
EXAMPLES = {"JEONGNEUNG": (2, 3, 9), "UIREUNG": (0, 5, 10), "SIMWOOJANG": (1, 3, 8)}
# Input with no words in it, in any script's punctuation.
IDLE = re.compile(r"^[\s.?!…·~,;:'\"\-_？！。，、；：“”‘’（）()~—]+$")


def _build_lines(pack):
    """Korean sentence -> its reviewed rendering in one language, for every site."""
    lines = {}
    for site_id in _site_profile.PROFILES:
        profile = _site_profile.profile(site_id)
        korean = [line for _, line in _persona_bible.INTERPRETATIONS[site_id]]
        if len(korean) != len(pack.interpretations[site_id]):
            raise ValueError("Interpretation renderings differ from the persona bible: " + pack.code)
        lines[site_id] = dict(zip(korean, pack.interpretations[site_id]))
        korean = [getattr(profile, field) for field in PROFILE_LINES] + list(profile.crisis)
        if len(korean) != len(pack.profile_lines[site_id]):
            raise ValueError("Fixed renderings differ from the site profile: " + pack.code)
        lines[site_id].update(zip(korean, pack.profile_lines[site_id]))
        lines[site_id].update(pack.shared_lines)
    return lines


LINES = {code: _build_lines(pack) for code, pack in _languages.PACKS.items()}


def line(site_id, korean, language):
    """A reviewed rendering of one exact Korean sentence, or None."""
    return LINES[language][site_id].get(korean)


def examples(site_id, language):
    korean = [text for _, text in _persona_bible.INTERPRETATIONS[site_id]]
    return [{"korean": korean[i], "rendering": line(site_id, korean[i], language)} for i in EXAMPLES[site_id]]


def crisis_lines(site_id, language):
    return [line(site_id, text, language) for text in _site_profile.profile(site_id).crisis]


def idle_line(site_id, language):
    return line(site_id, _site_profile.profile(site_id).idle, language)
