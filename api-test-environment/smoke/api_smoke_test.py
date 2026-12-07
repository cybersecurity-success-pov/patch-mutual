"""Functional API checks for TransactionSearchAPI against a running AltoroJ (stdlib only).

Usage: BASE_URL=http://localhost:8080 ALTORO_USER1_USERNAME=... ALTORO_USER1_PASSWORD=... \
       ALTORO_USER2_USERNAME=... ALTORO_USER2_PASSWORD=... python3 -I api_smoke_test.py
Seed data (DBUtil.initDB): jsmith owns 800002/800003, jdoe owns 800004/800005.
"""
import json
import os
import sys
import time
import unittest
import urllib.error
import urllib.parse
import urllib.request

BASE_URL = os.environ.get("BASE_URL", "http://localhost:8080").rstrip("/")
READY_TIMEOUT = int(os.environ.get("READY_TIMEOUT", "120"))


def credentials(prefix):
    """Read (username, password) for a seeded test user from the environment (set via .env / compose)."""
    user = os.environ.get(prefix + "_USERNAME")
    secret = os.environ.get(prefix + "_PASSWORD")
    if not user or not secret:
        raise SystemExit("Set %s_USERNAME and %s_PASSWORD (see .env.example)" % (prefix, prefix))
    return user, secret


def call(method, path, token=None, body=None, params=None, raw_query=None):
    url = BASE_URL + path
    if params is not None:
        url += "?" + urllib.parse.urlencode(params)
    elif raw_query is not None:
        url += "?" + raw_query
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url, data=data, method=method)
    if data is not None:
        req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            return resp.status, dict(resp.headers), resp.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as err:
        return err.code, dict(err.headers), err.read().decode("utf-8", "replace")


def wait_until_ready():
    deadline = time.time() + READY_TIMEOUT
    while time.time() < deadline:
        try:
            status, _, _ = call("GET", "/index.jsp")
            if status == 200:
                return
        except OSError:
            pass
        time.sleep(2)
    raise SystemExit("App not ready at %s after %ss" % (BASE_URL, READY_TIMEOUT))


def login(creds, attempts=10):
    """Log in and return a token that ApiAuthFilter accepts.

    Known pre-existing AltoroJ bug: LoginAPI appends 7 random bytes to the token and
    ApiAuthFilter checks it with matches(".*:.*"), which fails when those bytes contain
    CR/LF/NEL (~4% of tokens). Re-login until GET /api/login accepts the token.
    """
    username = creds[0]
    payload = {"username": creds[0], "password": creds[1]}
    for _ in range(attempts):
        status, _, body = call("POST", "/api/login", body=payload)
        if status != 200:
            raise AssertionError("login %s failed: %s %s" % (username, status, body))
        token = json.loads(body)["Authorization"]
        if call("GET", "/api/login", token)[0] == 200:
            return token
    raise AssertionError("no usable token for %s after %d logins" % (username, attempts))


class TransactionSearchTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.jsmith = login(credentials("ALTORO_USER1"))
        cls.jdoe = login(credentials("ALTORO_USER2"))

    def search(self, q, token=None):
        return call("GET", "/api/transactions/search", token or self.jsmith, params={"q": q})

    def test_requires_authentication(self):
        status, _, _ = call("GET", "/api/transactions/search", params={"q": "rent"})
        self.assertEqual(401, status)

    def test_returns_matches_with_rendered_notes(self):
        status, headers, body = self.search("rent")
        self.assertEqual(200, status, body)
        self.assertIn("application/json", headers.get("Content-Type", ""))
        data = json.loads(body)
        self.assertEqual(2, data["count"])
        self.assertTrue(all(t["accountId"] in ("800002", "800003") for t in data["transactions"]))
        self.assertTrue(any("<h2>Rent</h2>" in t["notesHtml"] for t in data["transactions"]))

    def test_case_insensitive(self):
        self.assertEqual(1, json.loads(self.search("RIVERSIDE")[2])["count"])

    def test_scoped_to_caller(self):
        self.assertEqual(0, json.loads(self.search("beanbox")[2])["count"])
        data = json.loads(self.search("beanbox", self.jdoe)[2])
        self.assertEqual(6, data["count"])
        self.assertTrue(all(t["accountId"] in ("800004", "800005") for t in data["transactions"]))

    def test_wildcards_and_sql_metacharacters_are_literal(self):
        for q in ("%", "_", "' OR '1'='1", "x') OR 1=1 --"):
            status, _, body = self.search(q)
            self.assertEqual(200, status, q)
            self.assertEqual(0, json.loads(body)["count"], q)

    def test_missing_query_is_400(self):
        status, _, body = call("GET", "/api/transactions/search", self.jsmith)
        self.assertEqual(400, status)
        self.assertIn("error", json.loads(body))

    def test_overlong_query_is_400(self):
        self.assertEqual(400, self.search("a" * 101)[0])


class StatementDownloadTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.jsmith = login(credentials("ALTORO_USER1"))
        cls.jdoe = login(credentials("ALTORO_USER2"))

    def download(self, name=None, token=None, raw_query=None):
        params = None if name is None else {"file": name}
        return call("GET", "/api/statements/download", token or self.jsmith, params=params, raw_query=raw_query)

    def test_requires_authentication(self):
        status, _, _ = call("GET", "/api/statements/download", params={"file": "800002-2019-03.csv"})
        self.assertEqual(401, status)

    def test_downloads_own_statement(self):
        status, headers, body = self.download("800002-2019-03.csv")
        self.assertEqual(200, status, body)
        self.assertTrue(headers.get("Content-Type", "").startswith("text/csv"))
        self.assertEqual('attachment; filename="800002-2019-03.csv"', headers.get("Content-Disposition"))
        self.assertEqual("nosniff", headers.get("X-Content-Type-Options"))
        self.assertTrue(body.startswith("date,description,type,amount"))

    def test_other_users_statement_is_404(self):
        self.assertEqual(404, self.download("800002-2019-03.csv", self.jdoe)[0])

    def test_missing_statement_is_404(self):
        self.assertEqual(404, self.download("800002-2020-01.csv")[0])

    def test_missing_parameter_is_400(self):
        self.assertEqual(400, self.download()[0])

    def test_traversal_and_bad_names_are_400(self):
        for name in ("../web.xml", "../../WEB-INF/web.xml", "/etc/passwd", "..\\web.xml",
                     "800002-2019-03.exe", "800002-2019-13.csv", "statement.csv"):
            self.assertEqual(400, self.download(name)[0], name)
        # double-encoded traversal
        self.assertEqual(400, self.download(raw_query="file=..%252F..%252FWEB-INF%252Fweb.xml")[0])


if __name__ == "__main__":
    print("Target: " + BASE_URL)
    wait_until_ready()
    result = unittest.main(verbosity=2, exit=False).result
    sys.exit(0 if result.wasSuccessful() else 1)
