#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""将 proxies/ 下的代理数据文件翻译为中文（城市名、匿名度、Unknown）。
协议名与 ISO 国家代码保持不变；没有通用中文译名的偏远城镇保留原文。
用法：python3 tools/translate_to_zh.py
"""
import csv
import json
import os
import re

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MAP_PATH = os.path.join(ROOT, "tools", "city_zh_map.json")

ANON = {
    "transparent": "透明",
    "anonymous": "匿名",
    "elite": "高匿",
    "透明": "透明",
    "匿名": "匿名",
    "高匿": "高匿",
}

with open(MAP_PATH, encoding="utf-8") as f:
    _maps = json.load(f)
PAIR_MAP = _maps["pair_map"]
CITY_MAP = _maps["city_map"]


def translate_city(city, country):
    if city is None:
        return "未知"
    city = city.strip()
    if not city or city.lower() == "unknown":
        return "未知"
    key = f"{city}|{country}"
    if key in PAIR_MAP:
        return PAIR_MAP[key]
    return CITY_MAP.get(city, city)


def translate_anonymity(value):
    return ANON.get(value, value)


def parse_scalar(raw):
    raw = raw.strip()
    if len(raw) >= 2 and raw[0] == "'" and raw[-1] == "'":
        return raw[1:-1].replace("''", "'")
    if len(raw) >= 2 and raw[0] == '"' and raw[-1] == '"':
        try:
            return json.loads(raw)
        except Exception:
            return raw[1:-1]
    return raw


def convert_json(path):
    with open(path, encoding="utf-8") as f:
        data = json.load(f)
    if not isinstance(data, list):
        return
    for rec in data:
        rec["anonymity"] = translate_anonymity(rec.get("anonymity", ""))
        geo = rec.setdefault("geolocation", {})
        geo["city"] = translate_city(geo.get("city", ""), geo.get("country", ""))
    with open(path, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)
        f.write("\n")


def convert_yaml(path):
    with open(path, encoding="utf-8") as f:
        lines = f.readlines()
    out = []
    country = ""
    for line in lines:
        m = re.match(r"^(\s+)country:\s*(.*?)\s*$", line)
        if m:
            country = parse_scalar(m.group(2))
            out.append(line)
            continue
        m = re.match(r"^(\s+)anonymity:\s*(.*?)\s*$", line)
        if m:
            val = translate_anonymity(parse_scalar(m.group(2)))
            out.append(f"{m.group(1)}anonymity: {val}\n")
            continue
        m = re.match(r"^(\s+)city:\s*(.*?)\s*$", line)
        if m:
            city = parse_scalar(m.group(2))
            zh = translate_city(city, country)
            if zh != city:
                out.append(f"{m.group(1)}city: {zh}\n")
            else:
                out.append(line)
            continue
        out.append(line)
    with open(path, "w", encoding="utf-8") as f:
        f.writelines(out)


def convert_csv(path):
    with open(path, encoding="utf-8", newline="") as f:
        rows = list(csv.reader(f))
    with open(path, "w", encoding="utf-8", newline="") as f:
        w = csv.writer(f, lineterminator="\n")
        for row in rows:
            if len(row) >= 3:
                row[2] = translate_city(row[2], row[1])
            w.writerow(row)


def main():
    count = 0
    for base, _dirs, files in os.walk(os.path.join(ROOT, "proxies")):
        for name in files:
            path = os.path.join(base, name)
            if name.endswith(".json"):
                convert_json(path)
                count += 1
            elif name.endswith(".yaml"):
                convert_yaml(path)
                count += 1
            elif name.endswith(".csv"):
                convert_csv(path)
                count += 1
    print(f"已翻译 {count} 个数据文件")


if __name__ == "__main__":
    main()
