"""Writes link-ios/apps.json, the source that SideStore and AltStore read.

Fill in a release:   python3 link-ios/tools/source.py <VisorLink.ipa> <release tag, like v2.67>
Compare only:        python3 link-ios/tools/source.py --check <VisorLink.ipa>

Version, size, checksum and permissions come out of the .ipa. Both stores refuse an app whose size, version or permissions
are not the ones in the source. What is new comes from docs/notes/<version>.md.
"""
import datetime, hashlib, json, pathlib, plistlib, re, sys, zipfile

HERE = pathlib.Path(__file__).resolve().parent.parent
FILE = HERE / "apps.json"
APP = "Payload/VisorLink.app/"
REPO = "https://github.com/Nokoding/visor-launcher"


def look(ipa):
    """The app's Info.plist and the usage descriptions of the app and its extensions."""
    with zipfile.ZipFile(ipa) as z:
        names = z.namelist()
        info = plistlib.loads(z.read(APP + "Info.plist"))
        assert info["CFBundleIdentifier"] == "com.nokoding.visorlink", info["CFBundleIdentifier"]
        inside = [APP] + [n[:-len("Info.plist")] for n in names if re.fullmatch(re.escape(APP) + r"PlugIns/[^/]+\.appex/Info\.plist", n)]
        asks = {}
        for folder in inside:
            p = plistlib.loads(z.read(folder + "Info.plist"))
            asks.update({k: v for k, v in p.items() if k.startswith("NS") and k.endswith("UsageDescription")})
            # an unsigned app has no list of entitlements inside. One that has some has to name them in the source
            assert b"\xfa\xde\x71\x71" not in z.read(folder + p["CFBundleExecutable"]), "entitlements in " + folder
    return info, asks, inside[1:]


def main():
    check = sys.argv[1] == "--check"
    ipa = pathlib.Path(sys.argv[2 if check else 1])
    info, asks, extensions = look(ipa)
    version = info["CFBundleShortVersionString"]
    source = json.loads(FILE.read_text())
    app = source["apps"][0]
    print("version", version, "build", info["CFBundleVersion"], "iOS", info["MinimumOSVersion"], "size", ipa.stat().st_size)
    print("extensions", [e.split("/")[-2] for e in extensions])
    print("asks for", json.dumps(asks, indent=1))
    if check:
        assert app["appPermissions"] == {"entitlements": [], "privacy": asks}, "apps.json lists other permissions"
        assert app["versions"][0]["version"] == version, "apps.json has another version on top"
        print("apps.json fits")
        return
    tag = sys.argv[2]
    app["appPermissions"] = {"entitlements": [], "privacy": asks}
    # no buildVersion: SideStore's guide tells people to leave the build out
    entry = {
        "version": version,
        "date": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "localizedDescription": (HERE / "docs/notes" / (version + ".md")).read_text().strip(),
        "downloadURL": f"{REPO}/releases/download/{tag}/visor-link-v{version}.ipa",
        "size": ipa.stat().st_size,
        "sha256": hashlib.sha256(ipa.read_bytes()).hexdigest(),
        "minOSVersion": info["MinimumOSVersion"],
    }
    app["versions"] = [entry] + [v for v in app["versions"] if v["version"] != version]
    FILE.write_text(json.dumps(source, indent=2) + "\n")
    print("wrote", FILE)


main()
