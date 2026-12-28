#!/usr/bin/env python3
"""Manifest policy check for the k8s/ folder.

Every container in a Deployment, StatefulSet, DaemonSet, Job or CronJob must:
  - have readiness, liveness and startup probes      (init containers are exempt)
  - set CPU and memory requests AND limits
  - use a pinned image: an explicit tag that isn't "latest", or a @sha256 digest
  - not run privileged, and set allowPrivilegeEscalation: false
  - run as non-root (runAsNonRoot: true on the pod or the container)

Usage:
  policy_check.py FILE.yaml [...]          check rendered manifests ("-" = stdin)
  policy_check.py --kustomize DIR [...]    render with `kubectl kustomize DIR` first

Exit code 0 = clean, 1 = violations (one line each), 2 = usage error.
Needs PyYAML (pip install pyyaml).
"""
from __future__ import annotations

import argparse
import subprocess
import sys
from typing import Iterable, Iterator

import yaml

WORKLOAD_KINDS = {"Deployment", "StatefulSet", "DaemonSet", "Job", "CronJob"}
PROBES = ("readinessProbe", "livenessProbe", "startupProbe")
RESOURCES = (("requests", "cpu"), ("requests", "memory"), ("limits", "cpu"), ("limits", "memory"))


def pod_spec(doc: dict) -> dict:
    spec = doc.get("spec") or {}
    if doc.get("kind") == "CronJob":
        spec = (spec.get("jobTemplate") or {}).get("spec") or {}
    return ((spec.get("template") or {}).get("spec")) or {}


def image_is_pinned(image: str) -> bool:
    if "@sha256:" in image:
        return True
    # the tag is after the last ":" that comes after the last "/" (registry ports have ":" too)
    last = image.rsplit("/", 1)[-1]
    if ":" not in last:
        return False
    tag = last.rsplit(":", 1)[1]
    return tag not in ("", "latest")


def check_doc(doc: dict) -> Iterator[str]:
    kind = doc.get("kind")
    if kind not in WORKLOAD_KINDS:
        return
    meta = doc.get("metadata") or {}
    where = f"{kind}/{meta.get('name', '?')}"
    spec = pod_spec(doc)
    pod_sc = spec.get("securityContext") or {}
    containers = [(c, False) for c in spec.get("containers") or []]
    containers += [(c, True) for c in spec.get("initContainers") or []]
    if not containers:
        yield f"{where}: no containers"
    for c, is_init in containers:
        name = f"{where} container {c.get('name', '?')}"
        image = c.get("image") or ""
        if not image_is_pinned(image):
            yield f"{name}: image '{image}' is not pinned (use a version tag or @sha256 digest, never latest)"
        res = c.get("resources") or {}
        for section, key in RESOURCES:
            if not (res.get(section) or {}).get(key):
                yield f"{name}: missing resources.{section}.{key}"
        if not is_init:
            for probe in PROBES:
                if probe not in c:
                    yield f"{name}: missing {probe}"
        sc = c.get("securityContext") or {}
        if sc.get("privileged"):
            yield f"{name}: runs privileged"
        if sc.get("allowPrivilegeEscalation") is not False:
            yield f"{name}: allowPrivilegeEscalation must be false"
        if not (sc.get("runAsNonRoot") or pod_sc.get("runAsNonRoot")):
            yield f"{name}: runAsNonRoot is not set (pod or container)"
        if sc.get("runAsUser") == 0 or (pod_sc.get("runAsUser") == 0 and "runAsUser" not in sc):
            yield f"{name}: runs as uid 0"


def check_docs(docs: Iterable[dict]) -> list[str]:
    violations: list[str] = []
    for doc in docs:
        if isinstance(doc, dict):
            violations.extend(check_doc(doc))
    return violations


def load_text(text: str) -> list[dict]:
    return [d for d in yaml.safe_load_all(text) if d]


def render_kustomize(path: str) -> str:
    return subprocess.run(
        ["kubectl", "kustomize", path], check=True, capture_output=True, text=True
    ).stdout


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("files", nargs="*", help="rendered manifest files ('-' for stdin)")
    parser.add_argument("--kustomize", action="append", default=[], metavar="DIR",
                        help="render this kustomization with kubectl and check it (repeatable)")
    args = parser.parse_args(argv)
    if not args.files and not args.kustomize:
        parser.print_usage(sys.stderr)
        return 2

    sources: list[tuple[str, str]] = []
    for f in args.files:
        sources.append((f, sys.stdin.read() if f == "-" else open(f, encoding="utf-8").read()))
    for d in args.kustomize:
        sources.append((d, render_kustomize(d)))

    failed = False
    for label, text in sources:
        docs = load_text(text)
        violations = check_docs(docs)
        workloads = sum(1 for d in docs if d.get("kind") in WORKLOAD_KINDS)
        if violations:
            failed = True
            print(f"FAIL {label}: {len(violations)} violation(s) in {workloads} workload(s)")
            for v in violations:
                print(f"  - {v}")
        else:
            print(f"OK   {label}: {workloads} workload(s), no violations")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
