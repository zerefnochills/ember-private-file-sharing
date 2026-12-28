#!/usr/bin/env python3
"""Example values for docs/design/receive-protocol-draft.md.

This checks that the specification can be implemented from its text alone. It is written against
the Noise specification and Python libraries, not against Ember's code. It is NOT part of the
product, must never handle real files, and uses fixed keys that are public in this file.

    python3 generate.py            compare with receive-draft-1.json
    python3 generate.py --write    write the file again
"""
import base64
import hashlib
import hmac
import json
import pathlib
import struct
import sys

from cryptography.hazmat.primitives.asymmetric.x25519 import X25519PrivateKey, X25519PublicKey
from cryptography.hazmat.primitives.ciphers.aead import ChaCha20Poly1305
from cryptography.hazmat.primitives.serialization import Encoding, PublicFormat

FILE = pathlib.Path(__file__).with_name("receive-draft-1.json")
MESSAGE, OUTER, TAG = 1024, 1, 16
OUTER_VERSION = b"\x01"


def b64(data):
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def blake2b(data, key=b""):
    return hashlib.blake2b(data, key=key, digest_size=32).digest()


def sub_key(master, number):
    """crypto_kdf_derive_from_key with Ember's context."""
    return hashlib.blake2b(b"", key=master, digest_size=32, salt=struct.pack("<QQ", number, 0),
                           person=b"EMBERv1_".ljust(16, b"\0")).digest()


def public(private):
    return private.public_key().public_bytes(Encoding.Raw, PublicFormat.Raw)


def key(first):
    """A recognisable test key: 32 bytes counting up."""
    return bytes((first + i) % 256 for i in range(32))


class Cipher:
    def __init__(self, k):
        self.k, self.n = k, 0

    def seal(self, ad, plain):
        nonce = b"\0" * 4 + struct.pack("<Q", self.n)
        self.n += 1
        return ChaCha20Poly1305(self.k).encrypt(nonce, plain, ad)


class Symmetric:
    """Noise section 5.2 for Noise_NKpsk0_25519_ChaChaPoly_BLAKE2s."""

    def __init__(self, prologue):
        name = b"Noise_NKpsk0_25519_ChaChaPoly_BLAKE2s"
        self.h = name.ljust(32, b"\0") if len(name) <= 32 else hashlib.blake2s(name).digest()
        self.ck, self.cipher = self.h, None
        self.mix_hash(prologue)

    def mix_hash(self, data):
        self.h = hashlib.blake2s(self.h + data).digest()

    def hkdf(self, material, count):
        def mac(k, data):
            return hmac.new(k, data, hashlib.blake2s).digest()
        temp, out, last = mac(self.ck, material), [], b""
        for i in range(1, count + 1):
            last = mac(temp, last + bytes([i]))
            out.append(last)
        return out

    def mix_key(self, material):
        self.ck, k = self.hkdf(material, 2)
        self.cipher = Cipher(k)

    def mix_key_and_hash(self, material):
        self.ck, temp, k = self.hkdf(material, 3)
        self.mix_hash(temp)
        self.cipher = Cipher(k)

    def seal(self, plain):
        sealed = self.cipher.seal(self.h, plain)
        self.mix_hash(sealed)
        return sealed

    def split(self):
        first, second = self.hkdf(b"", 2)
        return Cipher(first), Cipher(second)


def frame(kind, body, size):
    """type, length, body, zeros."""
    plain = bytes([kind]) + struct.pack(">H", len(body)) + body
    assert len(plain) <= size
    return plain.ljust(size, b"\0")


def build():
    host, label = b"links.example.org", "Rental documents".encode()
    request_id, session_id = bytes(range(0x10, 0x20)), bytes(range(0x20, 0x30))
    static, qr_key = X25519PrivateKey.from_private_bytes(key(1)), bytes(range(0xA0, 0xB0))
    e_sender, e_receiver = (X25519PrivateKey.from_private_bytes(key(n)) for n in (65, 129))
    n_receiver, n_sender = key(33), key(97)
    drop_id, k, delete_token = bytes(range(0x30, 0x40)), key(161), key(193)

    accepts, longest_hours = 0b0111, 12
    payload = b"\x01\x00" + public(static) + qr_key + bytes([accepts, longest_hours, len(label)]) + label
    prologue = b"ember-receive-v1" + bytes([len(host)]) + host + request_id + payload
    join_token, psk = blake2b(b"ember-join-v1", qr_key), blake2b(b"ember-psk-v1", qr_key)

    # -> psk, e, es
    state = Symmetric(prologue)
    state.mix_hash(public(static))
    state.mix_key_and_hash(psk)
    state.mix_hash(public(e_sender))
    state.mix_key(public(e_sender))
    state.mix_key(e_sender.exchange(static.public_key()))
    room = MESSAGE - OUTER - 32 - TAG
    m1 = OUTER_VERSION + public(e_sender) + state.seal(frame(1, b"", room))
    # <- e, ee
    commitment = blake2b(b"ember-commit-v1" + session_id + n_receiver)
    state.mix_hash(public(e_receiver))
    state.mix_key(public(e_receiver))
    state.mix_key(e_receiver.exchange(X25519PublicKey.from_public_bytes(public(e_sender))))
    m2 = OUTER_VERSION + public(e_receiver) + state.seal(frame(2, commitment, room))
    h = state.h
    to_receiver, to_sender = state.split()

    room = MESSAGE - OUTER - TAG
    summary = bytes([3]) + struct.pack(">Q", 4_194_304) + bytes([0b0011])
    m3 = OUTER_VERSION + to_receiver.seal(b"", frame(3, n_sender + summary, room))
    m4 = OUTER_VERSION + to_sender.seal(b"", frame(4, n_receiver, room))
    match = blake2b(b"ember-match-v1" + h + n_receiver + n_sender)
    code = int.from_bytes(match[:8], "big") % 1_000_000
    m5 = OUTER_VERSION + to_receiver.seal(b"", frame(5, b"\x01\x00", room))
    m6 = OUTER_VERSION + to_sender.seal(b"", frame(6, b"\x01\x00", room))
    delivery = drop_id + k + struct.pack(">Q", 1_800_000_000) + b"\x01"
    m7 = OUTER_VERSION + to_receiver.seal(b"", frame(7, delivery, room))
    m8 = OUTER_VERSION + to_sender.seal(b"", frame(8, b"", room))
    assert all(len(m) == MESSAGE for m in (m1, m2, m3, m4, m5, m6, m7, m8))

    proof = sub_key(k, 4)
    ticket = b"\x01\x01" + delete_token + blake2b(b"ember-opened-v1" + proof)
    return {
        "status": "DRAFT for review. Not implemented in Ember. All keys here are public.",
        "inputs": {
            "host": host.decode(), "label": label.decode(), "request_id": request_id.hex(), "session_id": session_id.hex(),
            "request_private_key": key(1).hex(), "qr_key": qr_key.hex(), "accepts": accepts, "longest_hours": longest_hours,
            "sender_ephemeral_private_key": key(65).hex(), "receiver_ephemeral_private_key": key(129).hex(),
            "receiver_number": n_receiver.hex(), "sender_number": n_sender.hex(), "drop_id": drop_id.hex(), "k": k.hex(),
            "drop_expires": 1_800_000_000, "open_once": True, "delete_token": delete_token.hex(),
        },
        "link": f"https://{host.decode()}/r/{b64(request_id)}#{b64(payload)}",
        "link_payload": payload.hex(), "join_token": b64(join_token), "psk": psk.hex(), "prologue": prologue.hex(),
        "commitment": commitment.hex(), "handshake_hash": h.hex(), "match_code": f"{code:06d}",
        "messages": [m.hex() for m in (m1, m2, m3, m4, m5, m6, m7, m8)],
        "opening_proof": proof.hex(), "ticket": f"https://{host.decode()}/t/{b64(drop_id)}#{b64(ticket)}",
    }


if __name__ == "__main__":
    text = json.dumps(build(), indent=2) + "\n"
    if "--write" in sys.argv:
        FILE.write_text(text)
    elif FILE.read_text() != text:
        sys.exit("receive-draft-1.json does not match the specification")
    print("ok, match code", json.loads(text)["match_code"])
