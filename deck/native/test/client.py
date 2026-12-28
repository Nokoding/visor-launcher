"""A pretend AirPlay sender for the host test. Checks the handshake of the real native server.

Usage: python3 -I client.py <classpath> <libdir> <workdir>
Needs the 'cryptography' package. Exits non zero on the first failed check.
"""
import hashlib
import os
import plistlib
import queue
import socket
import struct
import struct
import subprocess
import sys
import threading
import time

from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey, Ed25519PublicKey
from cryptography.hazmat.primitives.asymmetric.x25519 import X25519PrivateKey, X25519PublicKey
from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

CP, LIBDIR, WORK = sys.argv[1:4]
passed = 0


def check(cond, what):
    global passed
    if not cond:
        print("FAIL:", what)
        os._exit(1)
    passed += 1
    print("  ok", what)


class Server:
    def __init__(self, *extra):
        self.p = subprocess.Popen(["java", "-Djava.library.path=" + LIBDIR, "-cp", CP, "AirHostServer", WORK, *extra],
                                  stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)
        self.q = queue.Queue()
        self.seen = []
        threading.Thread(target=self._read, daemon=True).start()
        self.port = int(self.wait("port ").split()[1])

    def _read(self):
        for line in self.p.stdout:
            if line.startswith("EV "):
                self.q.put(line[3:].rstrip("\n"))
            elif os.environ.get("AIR_DEBUG"):
                print("   |", line.rstrip())

    def wait(self, prefix, timeout=10):
        for i, e in enumerate(self.seen):
            if e.startswith(prefix):
                return self.seen.pop(i)
        while True:
            try:
                e = self.q.get(timeout=timeout)
            except queue.Empty:
                check(False, "no event '%s' (had %s)" % (prefix, self.seen))
            if e.startswith(prefix):
                return e
            self.seen.append(e)

    def send(self, line):
        self.p.stdin.write(line + "\n")
        self.p.stdin.flush()

    def close(self):
        self.send("quit")
        self.wait("stopped")
        check(self.p.wait(timeout=10) == 0, "server stopped cleanly")


class Conn:
    def __init__(self, port):
        self.port = port
        self.s = socket.create_connection(("127.0.0.1", port), timeout=15)
        self.cseq = 0

    def request(self, method, url, body=b"", headers=None, protocol="RTSP/1.0"):
        h = dict(headers or {})
        if protocol == "RTSP/1.0":
            self.cseq += 1
            h["CSeq"] = str(self.cseq)
        else:
            h.setdefault("Host", "deck")
        h["Content-Length"] = str(len(body))
        head = "%s %s %s\r\n" % (method, url, protocol) + "".join("%s: %s\r\n" % kv for kv in h.items()) + "\r\n"
        self.s.sendall(head.encode() + body)
        data = b""
        while b"\r\n\r\n" not in data:
            chunk = self.s.recv(65536)
            if not chunk:
                return None, {}, b""
            data += chunk
        head, rest = data.split(b"\r\n\r\n", 1)
        lines = head.decode().split("\r\n")
        rh = dict(l.split(": ", 1) for l in lines[1:] if ": " in l)
        n = int(rh.get("Content-Length", 0))
        while len(rest) < n:
            rest += self.s.recv(65536)
        return int(lines[0].split()[1]), rh, rest

    def plist(self, method, url, obj, headers=None, protocol="RTSP/1.0"):
        h = dict(headers or {})
        h["Content-Type"] = "application/x-apple-binary-plist"
        return self.request(method, url, plistlib.dumps(obj, fmt=plistlib.FMT_BINARY), h, protocol)


def sha512(*parts):
    return hashlib.sha512(b"".join(parts)).digest()


def pair_verify(c, identity):
    """Returns the shared secret, or None when the server refuses this client."""
    mine = X25519PrivateKey.generate()
    my_pub = mine.public_key().public_bytes_raw()
    my_ed = identity.public_key().public_bytes_raw()
    code, _, body = c.request("POST", "/pair-verify", b"\x01\x00\x00\x00" + my_pub + my_ed)
    if len(body) != 96:
        return None
    server_pub, server_sig = body[:32], body[32:]
    secret = mine.exchange(X25519PublicKey.from_public_bytes(server_pub))
    key = sha512(b"Pair-Verify-AES-Key", secret)[:16]
    iv = sha512(b"Pair-Verify-AES-IV", secret)[:16]
    ctr = Cipher(algorithms.AES(key), modes.CTR(iv)).encryptor()
    signature = ctr.update(server_sig)
    Ed25519PublicKey.from_public_bytes(c.server_ed).verify(signature, server_pub + my_pub)
    check(True, "server signature verifies (X25519, Ed25519, AES-CTR)")
    mine_sig = ctr.update(identity.sign(my_pub + server_pub))
    code, _, _ = c.request("POST", "/pair-verify", b"\x00\x00\x00\x00" + mine_sig)
    check(code == 200, "server accepts the client signature")
    return secret


# the 2048 bit group of RFC 5054
N_HEX = """AC6BDB41324A9A9BF166DE5E1389582FAF72B6651987EE07FC3192943DB56050A37329CBB4A099ED8193E0757767A13D
D52312AB4B03310DCD7F48A9DA04FD50E8083969EDB767B0CF6095179A163AB3661A05FBD5FAAAE82918A9962F0B93B855F97993EC975EEAA8
0D740ADBF4FF747359D041D5C33EA71D281E446B14773BCA97B43A23FB801676BD207A436C6481F1D2B9078717461A5B9D32E688F877485445
23B524B0D57D5EA77A2775D2ECFA032CFBDBF52FB3786160279004E57AE6AF874E7303CE53299CCC041C7BC308D82A5698F3A8D0C38271AE35
F8E9DBFBB694B5C803D89F7AE435DE236D525F54759B65E372FCD68EF20FA7111F9E4AFF73"""
N = int("".join(N_HEX.split()), 16)
g = 2


def i2b(i):
    return i.to_bytes((i.bit_length() + 7) // 8, "big")


def H(*parts):
    return hashlib.sha1(b"".join(parts)).digest()


def pin_pair(c, user, pin, identity):
    code, _, body = c.plist("POST", "/pair-setup-pin", {"method": "pin", "user": user})
    r = plistlib.loads(body)
    salt, B = r["salt"], int.from_bytes(r["pk"], "big")
    a = int.from_bytes(os.urandom(32), "big")
    A = pow(g, a, N)
    pad = lambda v: v.to_bytes(256, "big")
    k = int.from_bytes(H(pad(N), pad(g)), "big")
    u = int.from_bytes(H(pad(A), pad(B)), "big")
    s = i2b(int.from_bytes(salt, "big"))
    x = int.from_bytes(H(s, H(("%s:%s" % (user, pin)).encode())), "big")
    S = pow((B - k * pow(g, x, N)) % N, a + u * x, N)
    K = H(i2b(S), b"\0\0\0\0") + H(i2b(S), b"\0\0\0\1")
    hn = bytes(p ^ q for p, q in zip(H(i2b(N)), H(i2b(g))))
    M = H(hn, H(user.encode()), s, i2b(A), i2b(B), K)
    code, _, body = c.plist("POST", "/pair-setup-pin", {"pk": i2b(A), "proof": M})
    if code != 200:
        return False
    proof = plistlib.loads(body)["proof"]
    check(proof == H(i2b(A), M, K), "server SRP proof matches (bignum shim)")
    key = sha512(b"Pair-Setup-AES-Key", K)[:16]
    iv = bytearray(sha512(b"Pair-Setup-AES-IV", K)[:16])
    iv[15] = (iv[15] + 1) & 255
    sealed = AESGCM(key).encrypt(bytes(iv), identity.public_key().public_bytes_raw(), None)
    code, _, body = c.plist("POST", "/pair-setup-pin", {"epk": sealed[:32], "authTag": sealed[32:]})
    check(code == 200, "server accepts the sealed client key")
    r = plistlib.loads(body)
    iv[15] = (iv[15] + 1) & 255
    server_key = AESGCM(key).decrypt(bytes(iv), r["epk"] + r["authTag"], None)
    check(server_key == c.server_ed, "server key comes back sealed with AES-GCM")
    return True


def fairplay(c):
    msg = bytearray(b"FPLY\x03\x01\x01\x00\x00\x00\x00\x04\x02\x00\x02\x00")
    code, _, body = c.request("POST", "/fp-setup", bytes(msg))
    check(code == 200 and len(body) == 142 and body[:4] == b"FPLY", "FairPlay first message answered")
    msg = bytearray(164)
    msg[:12] = b"FPLY\x03\x01\x03\x00\x00\x00\x00\x98"
    msg[12] = 2
    code, _, body = c.request("POST", "/fp-setup", bytes(msg))
    check(code == 200 and len(body) == 32 and body[:4] == b"FPLY", "FairPlay second message answered")


def hello(c):
    code, _, body = c.request("GET", "/info")
    # one sender at a time: until the server has seen the last connection close it answers 409
    for _ in range(50):
        if code != 409:
            break
        c.s.close()
        time.sleep(0.1)
        c.s = socket.create_connection(("127.0.0.1", c.port), timeout=15)
        code, _, body = c.request("GET", "/info")
    info = plistlib.loads(body)
    check(code == 200 and info["displays"][0]["width"] == 1280 and info["displays"][0]["height"] == 720,
          "GET /info offers 1280x720")
    code, _, c.server_ed = c.request("POST", "/pair-setup", os.urandom(32))
    check(code == 200 and len(c.server_ed) == 32, "pair-setup returns the server key")
    check(c.server_ed == info["pk"], "it is the key /info announced")


def open_session():
    print("-- open access")
    s = Server()
    check("ft=0x5A7FFEF7,0x0" in s.wait("txt-raop"), "raop record carries the feature bits")
    t = s.wait("txt-airplay")
    for k in ("deviceid=02:11:22:33:44:55", "features=", "model=AppleTV3,2", "pk=", "srcvers="):
        check(k in t, "airplay record has " + k)
    check(s.wait("alac ").split()[1:] == ["8", "1000", "-1000", "32767", "-32768"], "bundled ALAC decoder")
    check(s.wait("alac-long").split()[1] == "-1", "over long ALAC frame refused")

    c = Conn(s.port)
    hello(c)
    s.wait("connect")
    identity = Ed25519PrivateKey.generate()
    secret = pair_verify(c, identity)
    check(secret is not None, "pair-verify without a code")
    fairplay(c)

    code, _, body = c.plist("SETUP", "rtsp://deck/1", {
        "deviceID": "AA:BB:CC:DD:EE:01", "model": "iPhone15,2", "name": "Test Phone",
        "eiv": os.urandom(16), "ekey": b"FPLY\x01\x02\x01" + os.urandom(65),
        "timingProtocol": "NTP", "timingPort": 9, "isScreenMirroringSession": False})
    check(code == 200 and "timingPort" in plistlib.loads(body), "first SETUP (keys and timing)")
    check(s.wait("client").endswith("Test Phone / iPhone15,2"), "client name reaches Java")

    code, _, body = c.plist("SETUP", "rtsp://deck/1", {"streams": [{
        "type": 96, "ct": 2, "spf": 352, "audioFormat": 0x40000, "controlPort": 9, "usingScreen": False}]})
    stream = plistlib.loads(body)["streams"][0]
    check(code == 200 and stream["dataPort"] > 0, "audio stream set up (ALAC)")
    check(s.wait("audioFormat").split()[1:] == ["2", "352"], "audio format reaches Java")

    code, _, body = c.request("GET_PARAMETER", "rtsp://deck/1", b"volume\r\n", {"Content-Type": "text/parameters"})
    check(b"-12.5" in body, "the TV's volume is reported to the sender")
    c.request("SET_PARAMETER", "rtsp://deck/1", b"volume: -20.000000\r\n", {"Content-Type": "text/parameters"})
    check(s.wait("volume ").split()[1] == "-20.0", "sender volume reaches Java")
    dmap = b"minm" + struct.pack(">I", 4) + b"Song"
    dmap = b"mlit" + struct.pack(">I", len(dmap)) + dmap
    c.request("SET_PARAMETER", "rtsp://deck/1", dmap, {"Content-Type": "application/x-dmap-tagged"})
    check(s.wait("metadata").split()[1] == str(len(dmap)), "track metadata reaches Java")
    c.request("SET_PARAMETER", "rtsp://deck/1", b"\xff\xd8" + b"x" * 200000, {"Content-Type": "image/jpeg"})
    check(s.wait("cover").split()[1] == "200002", "cover art reaches Java")
    c.request("SET_PARAMETER", "rtsp://deck/1", b"progress: 100/200/44200\r\n", {"Content-Type": "text/parameters"})
    check(s.wait("progress").split()[1:] == ["100", "200", "44200"], "progress reaches Java")
    code, _, _ = c.plist("TEARDOWN", "rtsp://deck/1", {"streams": [{"type": 96}]})
    check(code == 200, "audio teardown")
    c.s.close()
    s.wait("disconnect")

    print("-- AirPlay video")
    h = Conn(s.port)
    sid = {"X-Apple-Session-ID": "0f8fad5b-d9cb-469f-a165-70867728950e"}
    code, _, body = h.request("GET", "/server-info", headers=sid, protocol="HTTP/1.1")
    check(code == 200 and b"deviceid" in body, "server-info answers")
    url = "https://example.invalid/clip/index.m3u8"
    code, _, _ = h.plist("POST", "/play", {"uuid": "7c9e6679-7425-40de-944b-e07fc1f90ae7", "Content-Location": url, "Start-Position-Seconds": 3.0},
                         sid, "HTTP/1.1")
    check(s.wait("play ").split()[1:] == [url, "3.0"], "play URL and start position reach Java")
    s.send("hls 120 30 0 0")
    s.wait("hls-set")
    code, _, body = h.request("GET", "/playback-info", headers=sid, protocol="HTTP/1.1")
    info = plistlib.loads(body)
    check(info["duration"] == 120 and info["position"] == 30 and info["rate"] == 0, "playback-info from Java state")
    h.request("POST", "/rate?value=1.000000", headers=sid, protocol="HTTP/1.1")
    check(s.wait("rate ").split()[1] == "1.0", "play/pause reaches Java")
    h.request("POST", "/scrub?position=60.000000", headers=sid, protocol="HTTP/1.1")
    check(s.wait("seek ").split()[1] == "60.0", "seek reaches Java")
    code, _, body = h.request("GET", "/playback-info", headers=sid, protocol="HTTP/1.1")
    check(60 <= plistlib.loads(body)["position"] < 62, "position moves on by the clock")
    h.request("POST", "/stop", headers=sid, protocol="HTTP/1.1")
    s.wait("stop")
    s.send("hls 120 120 0 1")
    s.wait("hls-set")
    h.request("GET", "/playback-info", headers=sid, protocol="HTTP/1.1")
    check(s.wait("videoReset").split()[1] == "2", "a finished video shuts the video session down")
    h.s.close()

    print("-- reset")
    s.send("reset")
    s.wait("reset-done")
    hello(Conn(s.port))
    s.close()


def pin_session():
    print("-- with the on screen code")
    s = Server("pin")
    c = Conn(s.port)
    hello(c)
    identity = Ed25519PrivateKey.generate()
    check(pair_verify(c, identity) is None, "an unknown client is refused")
    c.s.close()

    c = Conn(s.port)
    hello(c)
    c.request("POST", "/pair-pin-start")
    pin = s.wait("pin ").split()[1]
    check(len(pin) == 4 and pin.isdigit(), "a four digit code is shown")
    wrong = "%04d" % ((int(pin) + 1) % 10000)
    check(not pin_pair(c, "AA:BB:CC:DD:EE:01", wrong, identity), "a wrong code is refused")
    c.s.close()

    c = Conn(s.port)
    hello(c)
    c.request("POST", "/pair-pin-start")
    pin = s.wait("pin ").split()[1]
    check(pin_pair(c, "AA:BB:CC:DD:EE:01", pin, identity), "the right code pairs")
    check(pair_verify(c, identity) is not None, "and the paired client gets in")
    code, _, body = c.plist("SETUP", "rtsp://deck/1", {
        "deviceID": "AA:BB:CC:DD:EE:01", "model": "iPhone15,2", "name": "Test Phone",
        "eiv": os.urandom(16), "ekey": os.urandom(72), "timingProtocol": "NTP", "timingPort": 9})
    s.wait("register")
    check(True, "the client is remembered")
    c.s.close()
    c = Conn(s.port)
    hello(c)
    check(pair_verify(c, identity) is not None, "it needs no code the next time")
    s.close()


def closing_session():
    print("-- the sender closes the connection while its user types the code (what an iPhone does)")
    s = Server("pin")
    identity = Ed25519PrivateKey.generate()

    c = Conn(s.port)
    hello(c)
    code, _, _ = c.plist("SETUP", "rtsp://deck/1", {"deviceID": "AA:BB:CC:DD:EE:02", "model": "iPhone15,2", "name": "Early"})
    check(code == 401, "SETUP before pairing is refused when a code is needed")
    c.s.close()

    c = Conn(s.port)
    hello(c)
    c.request("POST", "/pair-pin-start")
    pin = s.wait("pin ").split()[1]
    c.s.close()
    s.wait("disconnect")
    check(not any(e.startswith("client ") for e in s.seen), "no sender counts as accepted before the code is typed")

    c = Conn(s.port)
    hello(c)
    check(pin_pair(c, "AA:BB:CC:DD:EE:02", pin, identity), "the same code still pairs on a new connection")
    check(pair_verify(c, identity) is not None, "and the sender gets in")
    s.close()


def codec_packet(c, width, height):
    """One unencrypted SPS and PPS packet of a mirror stream, with the picture size in its header."""
    sps, pps = b"\x67\x42\x00\x1f\xaa\xbb\xcc\xdd", b"\x68\xce\x3c\x80"
    payload = (b"\x01\x42\x00\x1f\xff\xe1" + len(sps).to_bytes(2, "big") + sps
               + b"\x01" + len(pps).to_bytes(2, "big") + pps)
    head = bytearray(128)
    head[0:4] = len(payload).to_bytes(4, "little")
    head[4], head[6], head[7] = 1, 0x16, 1
    for at, v in ((16, width), (20, height), (40, width), (44, height), (56, width), (60, height)):
        head[at:at + 4] = struct.pack("<f", v)
    c.sendall(bytes(head) + payload)


def mirror_session():
    print("-- a mirror that is rotated: a second parameter set with the sizes swapped")
    s = Server()
    c = Conn(s.port)
    hello(c)
    check(pair_verify(c, Ed25519PrivateKey.generate()) is not None, "pair-verify for the mirror")
    fairplay(c)
    code, _, _ = c.plist("SETUP", "rtsp://deck/1", {
        "deviceID": "AA:BB:CC:DD:EE:03", "model": "iPad14,1", "name": "Test Pad",
        "eiv": os.urandom(16), "ekey": b"FPLY\x01\x02\x01" + os.urandom(65),
        "timingProtocol": "NTP", "timingPort": 9, "isScreenMirroringSession": True})
    check(code == 200, "first SETUP of a mirror")
    code, _, body = c.plist("SETUP", "rtsp://deck/1", {"streams": [{"type": 110, "streamConnectionID": 1234567}]})
    port = plistlib.loads(body)["streams"][0]["dataPort"]
    check(code == 200 and port > 0, "the mirror stream is set up")
    v = socket.create_connection(("127.0.0.1", port), timeout=15)
    codec_packet(v, 720, 1280)
    check(s.wait("videoSize").split()[1:] == ["720", "1280"], "the first size arrives")
    codec_packet(v, 1280, 720)
    check(s.wait("videoSize").split()[1:] == ["1280", "720"], "turned on its side: the new size arrives too")
    codec_packet(v, 1280, 720)
    codec_packet(v, 720, 1280)
    check(s.wait("videoSize").split()[1:] == ["720", "1280"], "and turned back, with the unchanged packet not reported")
    check(not any(e.startswith(("videoSize", "reset", "videoReset", "disconnect")) for e in s.seen), "no reset and nothing else came with it")
    v.close()
    s.close()


open_session()
pin_session()
closing_session()
mirror_session()
print("PASS: %d checks" % passed)
