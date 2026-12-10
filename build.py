"""CastDim: reproducible SDK-only debug APK build using a local JDK 17+, no Gradle plugins."""
from pathlib import Path
import concurrent.futures
import hashlib
import os
import re
import shutil
import subprocess
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parent
TOOLS = ROOT / ".tools"
BUILD = ROOT / "build"
OUTPUT = ROOT / "output"
PACKAGES = (
    ("platform-35_r02.zip", "0bb560a90a7a2cbd0dd8348224d518b638fe7949", "android-35/android.jar"),
    ("build-tools_r35_windows.zip", "af059bb67cf7786f45ee0db85e2d24985df1b4b6", "android-15/aapt2.exe"),
)
MINIMUM_JDK = 17


def sdk_package(item):
    name, expected, marker = item
    archive = TOOLS / name
    if not archive.exists():
        print("Downloading official SDK package:", name, flush=True)
        urllib.request.urlretrieve("https://dl.google.com/android/repository/" + name, archive)
    actual = hashlib.sha1(archive.read_bytes()).hexdigest()
    if actual != expected:
        raise RuntimeError("SDK checksum mismatch: " + name)
    if not (TOOLS / marker).is_file():
        with zipfile.ZipFile(archive) as source:
            for entry in source.infolist():
                if not (TOOLS / entry.filename).resolve().is_relative_to(TOOLS.resolve()):
                    raise RuntimeError("Unsafe archive path")
            source.extractall(TOOLS)
    print("SDK package verified:", name, flush=True)


def jdk_major(home):
    try:
        for line in (home / "release").read_text(encoding="utf-8", errors="ignore").splitlines():
            if line.startswith("JAVA_VERSION="):
                version = line.split("=", 1)[1].strip().strip('"')
                parts = version.split(".")
                return int(parts[1]) if parts[0] == "1" else int(parts[0])
    except (OSError, ValueError, IndexError):
        pass
    try:
        text = subprocess.run([str(home / "bin" / javac_name()), "-version"],
                              capture_output=True, text=True, errors="ignore").stdout
        match = re.search(r"javac (\d+)", text)
        return int(match.group(1)) if match else None
    except OSError:
        return None


def javac_name():
    return "javac.exe" if os.name == "nt" else "javac"


def find_jdk():
    candidates = []
    for label in ("CASTDIM_JAVA_HOME", "JAVA_HOME"):
        value = os.environ.get(label)
        if value:
            candidates.append((label, Path(value)))
    for entry in os.environ.get("PATH", "").split(os.pathsep):
        if entry and (Path(entry) / javac_name()).is_file():
            candidates.append(("PATH", Path(entry).parent))
    checked = []
    for label, home in candidates:
        if not (home / "bin" / javac_name()).is_file():
            continue
        major = jdk_major(home)
        checked.append(f"{label}={home} (Java {major or '未知'})")
        if major and major >= MINIMUM_JDK:
            print(f"JDK: {home} (Java {major})", flush=True)
            return home
    raise SystemExit(f"未找到 JDK {MINIMUM_JDK}+。请将 CASTDIM_JAVA_HOME 指向 JDK {MINIMUM_JDK} 安装目录。\n"
                     "已检查候选：" + ("；".join(checked) or "无"))


def run(*args):
    print("Run:", str(args[0]), flush=True)
    subprocess.run([str(arg) for arg in args], cwd=ROOT, check=True)


def main():
    for path in (TOOLS, BUILD, OUTPUT, BUILD / "generated", BUILD / "classes", BUILD / "dex", ROOT / ".signing"):
        path.mkdir(parents=True, exist_ok=True)
    java_home = find_jdk()
    exe = ".exe" if os.name == "nt" else ""
    java = java_home / "bin" / f"java{exe}"
    javac = java_home / "bin" / f"javac{exe}"
    keytool = java_home / "bin" / f"keytool{exe}"
    with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
        list(pool.map(sdk_package, PACKAGES))
    sdk = TOOLS / "android-35/android.jar"
    bt = TOOLS / "android-15"
    run(bt / "aapt2.exe", "compile", "--dir", ROOT / "app/src/main/res", "-o", BUILD / "resources.zip")
    run(bt / "aapt2.exe", "link", "-o", BUILD / "resources.apk", "-I", sdk,
        "--manifest", ROOT / "app/src/main/AndroidManifest.xml", "--java", BUILD / "generated",
        "--min-sdk-version", "26", "--target-sdk-version", "32", "--version-code", "1", "--version-name", "1.0.0",
        BUILD / "resources.zip")
    sources = sorted((ROOT / "app/src/main/java").rglob("*.java")) + sorted((BUILD / "generated").rglob("*.java"))
    run(javac, "-encoding", "UTF-8", "-source", "8", "-target", "8", "-Xlint:deprecation",
        "-classpath", sdk, "-d", BUILD / "classes", *sources)
    classes = BUILD / "classes.jar"
    with zipfile.ZipFile(classes, "w", zipfile.ZIP_DEFLATED) as output:
        for path in sorted((BUILD / "classes").rglob("*.class")):
            output.write(path, path.relative_to(BUILD / "classes").as_posix())
    run(java, "-cp", bt / "lib/d8.jar", "com.android.tools.r8.D8", "--min-api", "26", "--lib", sdk,
        "--output", BUILD / "dex", classes)
    unsigned = BUILD / "unsigned.apk"
    shutil.copyfile(BUILD / "resources.apk", unsigned)
    with zipfile.ZipFile(unsigned, "a", zipfile.ZIP_DEFLATED) as output:
        for dex in sorted((BUILD / "dex").glob("*.dex")):
            output.write(dex, dex.name)
    run(bt / "zipalign.exe", "-f", "-p", "4", unsigned, BUILD / "aligned.apk")
    key = ROOT / ".signing/castdim-debug.jks"
    if not key.exists():
        run(keytool, "-genkeypair", "-keystore", key, "-storepass", "android",
            "-alias", "androiddebugkey", "-keypass", "android", "-keyalg", "RSA", "-keysize", "2048",
            "-validity", "10000", "-dname", "CN=CastDim local debug,O=Local development,C=CN")
    apk = OUTPUT / "CastDim-1.0.0-debug.apk"
    run(java, "-jar", bt / "lib/apksigner.jar", "sign", "--ks", key, "--ks-key-alias", "androiddebugkey",
        "--ks-pass", "pass:android", "--key-pass", "pass:android", "--out", apk, BUILD / "aligned.apk")
    run(java, "-jar", bt / "lib/apksigner.jar", "verify", "--verbose", "--print-certs", apk)
    run(bt / "aapt.exe", "dump", "badging", apk)
    digest = hashlib.sha256(apk.read_bytes()).hexdigest()
    print("APK:", apk, "\nBytes:", apk.stat().st_size, "\nSHA256:", digest, flush=True)


if __name__ == "__main__":
    main()
