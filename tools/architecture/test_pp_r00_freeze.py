"""Shared Git-blob helper retained for existing architecture fixtures.

The R00 source snapshot and exact-freeze verifier are retired. This legacy
module path remains because current architecture fixtures import ``git_blob``.
"""
import hashlib


def git_blob(data):
    # Git object identity, not a security signature.
    return hashlib.sha1(b"blob " + str(len(data)).encode("ascii") + b"\0" + data).hexdigest()
