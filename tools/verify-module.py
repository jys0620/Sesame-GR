"""Check the actual unsigned Normal and Compatible APKs using just the Python standard library."""
import re
import struct
from pathlib import Path
from zipfile import ZipFile

APK_ROOT = Path(__file__).resolve().parents[1] / "app/build/outputs/apk"
ENTRY = "io.github.Dragon813.sesame.bridge.SesameEntry"
ENTRY_TYPE = b"L" + ENTRY.replace(".", "/").encode("ascii") + b";"
SCOPES = ["com.eg.android.AlipayGphone", "com.alibaba.android.rimet"]
PROPERTIES = {
    "minApiVersion": "102",
    "targetApiVersion": "102",
    "staticScope": "true",
    "autoHotReload": "true",
}


def require(ok, message):
    if not ok:
        raise ValueError(message)


def dex_entries(data):
    """Use DEX type_ids for references and class_defs for definitions, never raw text matches."""
    require(data[:4] == b"dex\n", "Bad DEX magic")

    def uint(offset):
        return struct.unpack_from("<I", data, offset)[0]

    # D8 with minSdk 26 emits standard, single-header DEX files.
    require(uint(0x24) == 0x70, "Unsupported DEX header")
    strings = uint(0x3C)
    n_types, types_offset = struct.unpack_from("<II", data, 0x40)
    n_classes, classes_offset = struct.unpack_from("<II", data, 0x60)

    types = []
    for i in range(n_types):
        string_index = uint(types_offset + i * 4)
        pos = uint(strings + string_index * 4)
        while data[pos] & 0x80:  # skip ULEB128 length before the MUTF-8 bytes
            pos += 1
        pos += 1
        descriptor = data[pos:data.index(b"\0", pos)]
        require(not descriptor.lstrip(b"[").startswith(b"Lde/robv/android/xposed/"),
                f"Legacy Xposed type reference {descriptor!r}")
        types.append(descriptor)

    entries = 0
    for i in range(n_classes):
        offset = classes_offset + i * 32
        name = types[uint(offset)]
        require(not name.startswith(b"Lio/github/libxposed/api/"), f"Bundled API class {name!r}")
        if name == ENTRY_TYPE:
            require(types[uint(offset + 8)] == b"Lio/github/libxposed/api/XposedModule;",
                    f"{ENTRY} must extend XposedModule")
            entries += 1
    return entries


def verify(path):
    with ZipFile(path) as apk:
        names = apk.namelist()

        def lines(filename):
            name = "META-INF/xposed/" + filename
            require(names.count(name) == 1, f"Expected exactly one {name}")
            return [s.strip() for s in apk.read(name).decode("utf-8").splitlines()
                    if s.strip() and not s.lstrip().startswith("#")]

        require(lines("java_init.list") == [ENTRY], "Wrong module entry")
        require(sorted(lines("scope.list")) == sorted(SCOPES), "Unexpected static scope")
        props = {}
        for line in lines("module.prop"):
            key, separator, value = line.partition("=")
            key = key.strip()
            require(separator and key not in props, f"Invalid or duplicate property {key}")
            props[key] = value.strip()
        for key, value in PROPERTIES.items():
            require(props.get(key) == value, f"Expected {key}={value}")
        require("assets/xposed_init" not in names, "Legacy module entry found")

        # MODULE_SETTINGS is an intent category, not a dependency on the legacy Java API.
        manifest = apk.read("AndroidManifest.xml")
        for key in ("xposedmodule", "xposeddescription", "xposedminversion", "xposedscope"):
            require(all(key.encode(charset) not in manifest for charset in ("utf-8", "utf-16le")),
                    f"Legacy manifest metadata {key}")

        dex_files = [name for name in names if re.fullmatch(r"classes[0-9]*\.dex", name)]
        require(sum(dex_entries(apk.read(name)) for name in dex_files) == 1,
                f"Expected exactly one definition of {ENTRY}")
        print(f"Verified {path.name} ({len(dex_files)} DEX files)")


if __name__ == "__main__":
    for flavor in ("normal", "compatible"):
        apks = list((APK_ROOT / flavor / "release").glob("*.apk"))
        require(len(apks) == 1, f"Expected one {flavor} release APK, found {len(apks)}")
        verify(apks[0])
