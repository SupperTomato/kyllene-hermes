#!/usr/bin/env python3
"""A tiny CommonJS bundler: python3 -I cjsbundle.py <node_modules> <package> <global name> <out.js>.

Follows require('…') calls that resolve to files (relative paths, or packages in node_modules by their main field),
wraps each module in a function, and exposes the entry's exports as window[<global name>]. Requires that resolve to
nothing (sucrase has many inside the code it generates, as strings) are left to a stub that throws if ever called.
"""
import json, os, re, sys

nm, entry_pkg, global_name, out = sys.argv[1:5]
nm = os.path.abspath(nm)
REQ = re.compile(r"""require\(\s*(['"])([^'"\n]+)\1\s*\)""")


def as_file(path):
    for cand in (path, path + ".js", path + ".json", os.path.join(path, "index.js")):
        if os.path.isfile(cand):
            return cand
    return None


def package_main(name):
    root = os.path.join(nm, name)
    pj = os.path.join(root, "package.json")
    if not os.path.isfile(pj):
        return None
    meta = json.load(open(pj))
    main = meta.get("main") or "index.js"
    return as_file(os.path.join(root, main))


def resolve(from_file, spec):
    if spec.startswith("./") or spec.startswith("../"):
        return as_file(os.path.normpath(os.path.join(os.path.dirname(from_file), spec)))
    parts = spec.split("/")
    name = "/".join(parts[:2]) if spec.startswith("@") else parts[0]
    rest = "/".join(parts[2:] if spec.startswith("@") else parts[1:])
    if rest:
        return as_file(os.path.join(nm, name, rest))
    return package_main(name)


entry = package_main(entry_pkg)
modules = {}
links = {}
queue = [entry]
while queue:
    f = queue.pop()
    if f in modules:
        continue
    src = open(f, encoding="utf-8").read()
    if f.endswith(".json"):
        src = "module.exports = " + src + ";"
    modules[f] = src
    links[f] = {}
    for m in REQ.finditer(src):
        target = resolve(f, m.group(2))
        if target:
            links[f][m.group(2)] = target
            queue.append(target)

ids = {f: i for i, f in enumerate(sorted(modules))}
parts = ["(function(){var defs={},cache={};"]
for f, i in ids.items():
    table = json.dumps({k: ids[v] for k, v in links[f].items()})
    parts.append("defs[%d]=[%s,function(module,exports,require){%s\n}];" % (i, table, modules[f]))
parts.append(
    "function load(i){if(cache[i])return cache[i].exports;var m={exports:{}};cache[i]=m;var d=defs[i];"
    "d[1](m,m.exports,function(s){var t=d[0][s];if(t===undefined)throw new Error('not bundled: '+s);return load(t)});return m.exports}"
)
parts.append("window[%s]=load(%d);})();" % (json.dumps(global_name), ids[entry]))
open(out, "w", encoding="utf-8").write("\n".join(parts))
print(len(modules), "modules", sum(len(s) for s in modules.values()), "bytes before minifying")
