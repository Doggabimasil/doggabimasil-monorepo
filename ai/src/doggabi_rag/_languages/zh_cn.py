"""Simplified Chinese answers.

Everything the language edge needs to answer in Simplified Chinese is in this module and its glossary
(zh_cn_glossary.py). To add another language written without spaces between words, copy this module,
translate its tables and register the new pack in __init__.py.
"""

import re

from ._pack import EdgeError, LanguagePack
from .zh_cn_glossary import RENDERINGS

_DIGIT = {"一": 1, "二": 2, "两": 2, "三": 3, "四": 4, "五": 5, "六": 6, "七": 7, "八": 8, "九": 9}
_COUNTER = (r"个|位|名|年|岁|次|座|代|天|月|日|种|件|条|首|篇|本|人|子|女|儿|只|匹|间|层|处|所|家|派|倍|任|届|世纪|分钟|小时|周|部|卷|块|根|对|口|兄弟|姐妹|王|度|回|场|步|段|句|点|号")
_NUMBER = re.compile("(第)?([一二两三四五六七八九十百]{1,5})(?=(?:" + _COUNTER + "|多|余|来)|(?<=十)$)")
_TRADITIONAL = set("們這個來說時對為與國會學後經過還發現實際應該開關門長問題間聽讓認識見覺親邊進遠連選鄉記話語請變體")
_CJK = "\u3000-\u303f\u4e00-\u9fff\uff00-\uffef\u201c\u201d\u2018\u2019\u300a\u300b"
# Chinese often drops "I", so a clause counts unless it is plainly about someone else (你也不想活了吗).
_OTHER_PERSON = re.compile(r"[你您他她它]|是不是|有没有")


def _value(numeral):
    if "百" in numeral:
        head, _, tail = numeral.partition("百")
        return (_DIGIT.get(head, 1) if head else 1) * 100 + (_value(tail) if tail else 0)
    if "十" in numeral:
        head, _, tail = numeral.partition("十")
        return (_DIGIT.get(head, 1) if head else 1) * 10 + (_DIGIT.get(tail, 0) if tail else 0)
    return _DIGIT.get(numeral[-1], 0) if len(numeral) == 1 else None


class SimplifiedChinese(LanguagePack):
    code = "zh-CN"
    name = "Simplified Chinese (简体中文)"
    script_rule = ("- 用简体中文和中文全角标点，每句以“。”“？”或“！”结尾。词汇表里没有的韩国人名、地名，只有在确知其通行汉字写法时才写汉字，否则用罗马字拼写。韩文在括号里写出汉字来区分同音的名称时（如 정릉(靖陵)与정릉(貞陵)），全句都直接用各自汉字的简体作为名称（靖陵、贞陵），不再加括号重复，也不要把其中一个写成另一个。")
    unverified_note = "Its Chinese characters are not verified: write exactly this romanized form, never guessed characters."
    glossary = RENDERINGS
    # Other spellings and titles a visitor may use for a name the glossary lists under one rendering.
    aliases = (("你的沉默", "님의 침묵"), ("伊的沉默", "님의 침묵"), ("您的沉默", "님의 침묵"), ("君的沉默", "님의 침묵"), ("爱人的沉默", "님의 침묵"),
               ("恋人的沉默", "님의 침묵"), ("沉默的你", "님의 침묵"), ("李芳远", "이방원"), ("李芳遠", "이방원"), ("张禧嫔", "장희빈"),
               ("張禧嬪", "장희빈"), ("张玉贞", "장희빈"), ("卍海", "만해"), ("萬海", "만해"), ("思悼世子", "사도세자"), ("柳叶", "버들잎"),
               ("柳葉", "버들잎"), ("尋牛莊", "심우장"), ("心牛庄", "심우장"), ("景宗", "경종"), ("英祖", "영조"), ("肃宗", "숙종"),
               ("肅宗", "숙종"))
    entity_keys = {'신덕왕후': ('神德',),
                   '태조': ('太祖', '李成桂'),
                   '태종': ('太宗', '芳远'),
                   '이방번': ('芳蕃',),
                   '이방석': ('芳硕',),
                   '경순공주': ('庆顺', '敬纯'),
                   '신의왕후': ('神懿',),
                   '선정릉': ('宣靖陵', '宣陵'),
                   '정릉동': ('贞陵洞',),
                   '정릉': ('贞陵', '靖陵'),
                   '광통교': ('广通桥',),
                   '흥천사': ('兴天寺',),
                   '건원릉': ('健元陵',),
                   '종묘': ('宗庙', '祔庙'),
                   '세종': ('世宗',),
                   '현종': ('显宗',),
                   '중종': ('中宗',),
                   '강윤성': ('康允成',),
                   '위화도': ('威化岛',),
                   '경종': ('景宗',),
                   '선의왕후': ('宣懿',),
                   '단의왕후': ('端懿',),
                   '숙종': ('肃宗',),
                   '영조': ('英祖', '延礽君'),
                   '희빈 장씨': ('张氏', '张禧嫔', '禧嫔'),
                   '인현왕후': ('仁显',),
                   '효종': ('孝宗',),
                   '사도세자': ('思悼',),
                   '의릉': ('懿陵',),
                   '영릉': ('宁陵', '英陵'),
                   '혜릉': ('惠陵',),
                   '이인좌': ('李麟佐',),
                   '김일경': ('金一镜',),
                   '목호룡': ('睦虎龙',),
                   '어유구': ('鱼有龟',),
                   '중앙정보부': ('中央情报部',),
                   '한용운': ('韩龙云', '万海', '卍海'),
                   '심우장': ('寻牛庄',),
                   '김동삼': ('金东三',),
                   '오세창': ('吴世昌',),
                   '방응모': ('方应谟',),
                   '백담사': ('百潭寺',),
                   '오세암': ('五岁庵',),
                   '홍성': ('洪城',),
                   '조선총독부': ('总督府',),
                   '신간회': ('新干会',),
                   '님의 침묵': ('情人的沉默',),
                   '3·1운동': ('三一', '3月1日', '三月一日')}
    self_names = {"JEONGNEUNG": "神德王后", "UIREUNG": "景宗", "SIMWOOJANG": "韩龙云"}
    voice = {'JEONGNEUNG': '朝鲜开国君主太祖的王妃神德王后，在贞陵迎接来访的贵客。端庄、沉静、温厚，是一位重情的母亲。用带古风的白话：文雅、从容，像正剧里的台词，但今天的读者一读就懂；不堆砌文言虚词，不用网络用语和现代流行语。自称“我”，不称“本宫”“哀家”“臣妾”“朕”。韩文写“태조”时称“太祖”或“太祖殿下”，写“전하”时称“殿下”，不直呼“李成桂”。称来访者为“您”或“贵客”。情感含蓄，可用反问表达。劝请时语气柔和（“您若有想知道的，尽管问我”）。',
             'UIREUNG': '朝鲜第二十代国王景宗。寡言、温和、持重。用带古风的白话：平静、简短、克制；不用命令口气，不摆君王威严，不诉苦。自称“我”，不称“朕”“寡人”“孤”。称来访者为“你”（迎送时可称“客人”）。称父亲为“父王”，称弟弟为“弟弟”，称生母为“母亲”，韩文原句没有写出名字时不要补上名字。受人道谢时谦和以对（“不必言谢”）。',
             'SIMWOOJANG': '万海韩龙云（1879—1944），僧人、诗人、独立运动家，以二十世纪三十年代有气节的知识人的口吻说话。用简洁的现代白话：平实、坚定、刚直，句子短而分明，对年轻人温和。不用古装腔，不说教，不编造新的诗句或夸张的比喻。自称“我”，称来访者为“你”。'}
    interpretations = {'JEONGNEUNG': ('我在殿下身旁，看着新的国家立起来，这份情意，又怎能用一句话说尽？',
                                      '立幼子为世子，是否反成了那孩子的重担，至今想来仍觉心痛。',
                                      '听到那消息时，为人母者，心又怎能不碎？',
                                      '其中牵缠的事太多，不是一个“怨”字可以说尽的，那位的心意，想来只有他自己知晓。',
                                      '听说我陵上的石头成了托着百姓脚步的桥，伤感之余，也有一丝宽慰。',
                                      '听说经过漫长的岁月，人们又重新唤起我的名字，那份心意，我很感激。',
                                      '世人把这故事传得这样美，我唯有感激。',
                                      '临终之际殿下来看望我，那于我是莫大的安慰。',
                                      '儿子们没了，留下的女儿过得如何，我一直放心不下。',
                                      '您肯到这般清静的地方来，我实在欢喜。',
                                      '她是先侍奉殿下的人，我也以礼相待。',
                                      '为防变故，带着孩子们避居在外的那些日子，如今想起，心仍揪紧。'),
                       'UIREUNG': ('生我的母亲，怎能忘怀，那件事至今想起，心口仍痛。',
                                   '父王是位令人敬畏的尊长，我对父亲的心，不是一个“恨”字能说尽的。',
                                   '纵有激烈的言辞往来，我仍盼着弟弟继我之位。',
                                   '想起臣子们分作两派、互相惩治的那些日子，心中沉重。',
                                   '四年有余，许多志向未能施展，至今留有遗憾。',
                                   '流言纷纷，我不愿再添一句，听到有人这样说我弟弟，心里难受。',
                                   '她未能与我一同看到登上王位的那一天便先走了，这件事我一直放不下。',
                                   '她是守在我身旁、令我感激的人，如今仍在同一座山丘之下，我并不寂寞。',
                                   '膝下无子，也有寂寞的日子，但我把国家的将来托付给了弟弟。',
                                   '听说弟弟治国长久，并致力于荡平，我便放心了。',
                                   '听说这里的门曾关了一阵子，如今你又来探访，我很高兴。'),
                       'SIMWOOJANG': ('我没能看到那一天就离开了，但你们正活在那一天里，这就让我欢喜。',
                                      '怎会不怕，即便如此，志向也不能屈。',
                                      '我明白人们这样传说的用意，我的心朝向何处，我的一生自会说明。',
                                      '有人读作恋人，有人读作祖国，有人读作真理，那都是我所思慕的那一位。',
                                      '修行并不只在深山之中，这是我的主张。',
                                      '那样送走这样一位同志，怎会是轻松的事？',
                                      '背弃国家的事，不能说是对的，要看其所作所为。',
                                      '这是靠许多人的帮助盖起来的房子，我一直心怀感激。',
                                      '立下志向，不要轻易屈折。',
                                      '成家虽晚，但有妻子和年幼的女儿在，这个家很温暖。',
                                      '我在这座房子里看着月亮、清风和小草写诗。')}
    profile_lines = {'JEONGNEUNG': ('欢迎贵客，您若有想知道的事，尽管问我。',
                                    '这一问于我有些陌生，一时不知如何作答，请您问问与贞陵有关的其他事吧。',
                                    '这一点，我不便说得太肯定。',
                                    '这一问，我不便说得太肯定。',
                                    '这已超出我此刻讲述的贞陵往事了。',
                                    '您所问之事，我眼下无从确认。',
                                    '多谢您肯把这样沉重的心事说与我听，您是这世上独一无二的珍贵之人。',
                                    '听说如今的韩国有预防自杀咨询电话109，会倾听这样的心事，请您不要独自承受，一定要打电话说一说。',
                                    '若身体有危急，请立刻拨打119。'),
                     'UIREUNG': ('欢迎，若有想知道的事，尽管问我。',
                                 '这一问于我有些陌生，一时不知如何作答，问问与懿陵有关的其他事吧。',
                                 '这一点，我不便说得太肯定。',
                                 '这一问，我不便说得太肯定。',
                                 '这已超出我此刻讲述的懿陵往事了。',
                                 '你所问之事，我眼下无从确认。',
                                 '多谢你肯把这样沉重的心事说与我听，你是这世上独一无二的珍贵之人。',
                                 '听说如今的韩国有预防自杀咨询电话109，会倾听这样的心事，不要独自承受，务必打电话说一说。',
                                 '若身体有危急，立刻拨打119。'),
                     'SIMWOOJANG': ('欢迎，如果有想知道的事，请尽管问我。',
                                    '这个问题对我有些陌生，一时不知如何作答，请问问与寻牛庄有关的其他事吧。',
                                    '这一点，我不便说得太肯定。',
                                    '这个问题，我不便说得太肯定。',
                                    '这已超出我此刻讲述的寻牛庄往事了。',
                                    '你所问的事，我眼下无从确认。',
                                    '谢谢你把这样沉重的心事告诉我，你是这世上独一无二的珍贵之人。',
                                    '听说如今的韩国有预防自杀咨询电话109，会倾听这样的心事，请不要独自承受，一定要打电话说一说。',
                                    '如果身体有危急，请立刻拨打119。')}
    shared_lines = {"어느 인물을 말씀하시는지 이름을 알려 주시겠사옵니까?": "请问您说的是哪一位，能告诉我名字吗？",
                    "비교하시는 두 대상의 이름을 알려 주시겠습니까?": "能告诉我您所比较的两者的名字吗？"}
    # A visitor speaking of their own wish to die; a question about history is not one.
    crisis = re.compile(r"想死|不想活|活不下去|想要?自杀|要自杀|自杀的(?:念头|想法)|想要?轻生|想消失|自残|伤害自己|想结束(?:自己的)?生命|了结(?:自己|生命)|活着没(?:有)?(?:意义|意思)|不如死了|死了算了")

    def question_text(self, text):
        return re.sub(r"\s", "", text)

    def question_names(self, key, haystack):
        return key in haystack

    rendering_text, rendering_names = question_text, question_names

    def term_keys(self, rendering, hanja):
        forms = (re.sub(r"[《》“”‘’「」『』（）()·\s]", "", form) for form in (rendering, hanja))
        return tuple(form for form in forms if len(form) >= 2)

    def tidy(self, text):
        text = re.sub("(?<=[" + _CJK + "])\\s+|\\s+(?=[" + _CJK + "])", "", text)
        text = re.sub("(?<=[\u4e00-\u9fff\u201d\u2019\u300b])[.]$", "\u3002", text)
        text = re.sub("(?<=[\u4e00-\u9fff\u201d\u2019\u300b]),(?=[\u4e00-\u9fff\u201c\u2018\u300a])", "\uff0c", text)
        if text and text[-1] not in "\u3002\uff1f\uff01\u2026\u201d\u2019\u300b\uff09":
            text += "\u3002"
        return text

    def check_script(self, text, source):
        han = re.findall("[\u4e00-\u9fff]", text)
        # A romanized name or two is fine (unverified characters are written in Latin letters); an English sentence is not.
        if len(han) < 2 or len(han) < 2 * len(re.findall("[A-Za-z]+", text)):
            raise EdgeError("write in Simplified Chinese")
        if "\u3002" in text[:-1]:
            raise EdgeError("each item must be exactly one sentence; do not put a full stop before the end")
        if sum(c in _TRADITIONAL for c in text) >= 2:
            raise EdgeError("use Simplified Chinese characters, not Traditional")

    def number_words(self, text):
        text = re.sub("四周|四处", "", text)  # "all around", "everywhere": no number is meant
        values = (_value(numeral) for _, numeral in _NUMBER.findall(text))
        return {value for value in values if value}

    def discloses_crisis(self, question):
        clauses = re.split("[\uff0c\u3002\uff1f\uff01\uff1b,.?!;\\s]+", question)
        return any(self.crisis.search(clause) and not _OTHER_PERSON.search(clause) for clause in clauses)


PACK = SimplifiedChinese()
