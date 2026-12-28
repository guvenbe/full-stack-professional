"""Unit tests for the manifest policy (python3 -m unittest discover -s k8s/tests -v).

The overlay tests render with `kubectl kustomize`, so kubectl must be on the PATH.
"""
import pathlib
import shutil
import subprocess
import sys
import unittest

HERE = pathlib.Path(__file__).resolve().parent
K8S = HERE.parent
sys.path.insert(0, str(HERE))

import policy_check  # noqa: E402


def render(path: pathlib.Path) -> list:
    out = subprocess.run(["kubectl", "kustomize", str(path)], check=True, capture_output=True, text=True).stdout
    return policy_check.load_text(out)


class ImagePinning(unittest.TestCase):
    def test_pinned(self):
        for image in ("apache/kafka:4.4.0", "localhost:5000/app:1.2", "app@sha256:" + "a" * 64,
                      "amigoscode/amigoscode-api:local"):
            self.assertTrue(policy_check.image_is_pinned(image), image)

    def test_not_pinned(self):
        for image in ("nginx", "nginx:latest", "localhost:5000/app", ""):
            self.assertFalse(policy_check.image_is_pinned(image), image)


class BrokenFixture(unittest.TestCase):
    def test_every_rule_fires(self):
        docs = policy_check.load_text((HERE / "fixtures" / "broken-deployment.yaml").read_text())
        violations = "\n".join(policy_check.check_docs(docs))
        for expected in ("missing readinessProbe", "missing livenessProbe", "missing startupProbe",
                         "image 'nginx:latest' is not pinned", "image 'nginx' is not pinned",
                         "missing resources.limits.memory", "runs privileged",
                         "allowPrivilegeEscalation must be false", "runAsNonRoot is not set"):
            self.assertIn(expected, violations)


@unittest.skipIf(shutil.which("kubectl") is None, "kubectl not installed")
class RenderedOverlays(unittest.TestCase):
    def assert_clean(self, path: pathlib.Path, min_workloads: int):
        docs = render(path)
        workloads = [d for d in docs if d.get("kind") in policy_check.WORKLOAD_KINDS]
        self.assertGreaterEqual(len(workloads), min_workloads)
        self.assertEqual([], policy_check.check_docs(docs))

    def test_base(self):
        self.assert_clean(K8S / "base", 5)

    def test_local(self):
        self.assert_clean(K8S / "overlays" / "local", 6)

    def test_local_full(self):
        self.assert_clean(K8S / "overlays" / "local-full", 9)

    def test_everything_lands_in_the_amigoscode_namespace(self):
        # regression: components added in an overlay ignored base's `namespace:` and went to "default"
        for overlay in ("local", "local-full"):
            for doc in render(K8S / "overlays" / overlay):
                if doc["kind"] != "Namespace":
                    self.assertEqual("amigoscode", doc["metadata"].get("namespace"),
                                     f"{overlay}: {doc['kind']}/{doc['metadata']['name']}")

    def test_no_secret_beyond_compose_defaults(self):
        # the only Secret values allowed in git are the dev defaults docker-compose.yml commits
        allowed = {"password", "foobar_123456789_foobar_123456789_foobar_123456789_foobar_123456789"}
        import base64
        for doc in render(K8S / "overlays" / "local-full"):
            if doc.get("kind") == "Secret":
                for key, value in (doc.get("data") or {}).items():
                    self.assertIn(base64.b64decode(value).decode(), allowed, key)


if __name__ == "__main__":
    unittest.main()
