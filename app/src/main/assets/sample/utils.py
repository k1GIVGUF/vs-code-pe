"""utils.py — Python 示例：文本统计与词频（内置 PocketPy 可直接运行）"""


def word_count(text: str) -> int:
    """统计单词数量"""
    words = [w for w in text.replace("\n", " ").replace(",", " ").split(" ") if w.strip()]
    return len(words)


def top_words(text: str, limit: int = 5):
    counts = {}
    for w in text.lower().replace("\n", " ").replace(",", " ").split(" "):
        w = w.strip(" .!?:;\"'()")
        if not w:
            continue
        counts[w] = counts.get(w, 0) + 1
    items = sorted(counts.items(), key=lambda kv: (-kv[1], kv[0]))
    return items[:limit]


class TextStats:
    def __init__(self, text: str):
        self.text = text

    @property
    def lines(self) -> int:
        return self.text.count("\n") + 1

    def summary(self) -> dict:
        return {
            "lines": self.lines,
            "words": word_count(self.text),
            "top": top_words(self.text),
        }


if __name__ == "__main__":
    sample = """VS Code Mobile brings a fast editor, a C++ core engine and a
Python runtime to your phone. Edit code, run it, and see results instantly.
Code on the go with VS Code Mobile."""
    print(TextStats(sample).summary())
