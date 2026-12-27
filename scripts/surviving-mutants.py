#!/usr/bin/env python3
"""変異テストで生き残った変異体のうち、自分で書いた行のものを表示する。

コンパイラが作った命令は、ソースの行に対応する処理がないので除く。除くのは次の3つ。
- データクラスとシリアライズのメソッド
- 中断できる関数がnullを返す変異（戻り値のUnitは誰も読まない）
- 中断できる関数のうち、分岐の書かれていない行の条件の変異（中断したかどうかの判定）
生き残りがあれば終了コード1を返す。
"""
import re
import sys
import xml.etree.ElementTree as ET

GENERATED_METHODS = re.compile(
    r"^(component\d+|copy(\$default)?|equals|hashCode|toString|write\$Self.*|serializer|childSerializers"
    r"|deserialize|serialize|getDescriptor|typeParametersSerializers|create|invokeSuspend\$.*|<clinit>)$"
)
GENERATED_CALLS = re.compile(
    r"kotlin/ResultKt::throwOnFailure|kotlin/jvm/internal/Intrinsics|coroutines/intrinsics|InlineMarker"
    r"|kotlin/jdk7/AutoCloseableKt::closeFinally"
)


BRANCH = re.compile(r"\b(if|when|while)\b|&&|\|\||\?\.|\?:|->")


def is_suspension_check(mutation, text):
    suspending = "Lkotlin/coroutines/Continuation;" in mutation.findtext("methodDescription") or mutation.findtext(
        "mutatedMethod"
    ).startswith("invokeSuspend")
    description = mutation.findtext("description")
    return suspending and (
        description.startswith("replaced return value with null")
        or description == "negated conditional"
        and not BRANCH.search(text)
    )


def is_generated(mutation, source_lines):
    klass, method = mutation.findtext("mutatedClass"), mutation.findtext("mutatedMethod")
    line = int(mutation.findtext("lineNumber"))
    if "$serializer" in klass or klass.endswith("$Companion") or GENERATED_METHODS.match(method):
        return True
    if GENERATED_CALLS.search(mutation.findtext("description")):
        return True
    if is_suspension_check(mutation, source_lines[line - 1] if 0 < line <= len(source_lines) else ""):
        return True
    text = source_lines[line - 1].strip() if 0 < line <= len(source_lines) else ""
    return not text or text.startswith(("data class", "@Serializable", "class "))


def main(report, sources):
    survivors, killed = [], 0
    for mutation in ET.parse(report).getroot():
        path = f"{sources}/{mutation.findtext('mutatedClass').rsplit('.', 1)[0].replace('.', '/')}/{mutation.findtext('sourceFile')}"
        try:
            lines = open(path, encoding="utf-8").read().splitlines()
        except FileNotFoundError:
            continue
        if is_generated(mutation, lines):
            continue
        if mutation.get("detected") == "true":
            killed += 1
            continue
        line = int(mutation.findtext("lineNumber"))
        survivors.append((mutation.findtext("sourceFile"), line, mutation.findtext("description"), lines[line - 1].strip()))
    for name, line, description, text in sorted(set(survivors)):
        print(f"{name}:{line} {description}\n    {text}")
    print(f"検出 {killed}、生き残り {len(survivors)}")
    return 1 if survivors else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1], sys.argv[2]))
