# Reverse Engineering Toolkit (`scripts/re_toolkit/`)

Self-contained, headless Docker environment for clean-room Android APK and native `.so` (ARM64 / ARM32 / x86 / x86_64) reverse engineering and deobfuscation.

This toolkit exists to support LocalVitals' **100% direct local BLE** architecture (`D-022` in [`decisions.md`](../decisions.md)) when onboarding new Bluetooth health devices (smartwatches, smart scales, smart tape measures, blood pressure monitors, etc.) without installing reverse-engineering packages on the host OS.

> **Privacy & Clean-Room Policy:** Never commit proprietary APKs, extracted `.so` binaries, decompiled source trees, or Ghidra project databases to git. Both `workspace/` and `ghidra_projects/` are gitignored. Commit only clean-room protocol specifications (`docs/`), anonymized byte-level test vectors, and original driver implementations.

---

## Included Tools

| Category | Tool / Library | Purpose |
| --- | --- | --- |
| **Native `.so` / ELF** | **Ghidra 12.2** (`analyzeHeadless` + `pyghidra 3.2.0`) | Automated headless disassembly, decompilation to C pseudocode, and Python 3 scripting on JDK 25 |
| **Native `.so` / ELF** | `binutils` (`aarch64-linux-gnu-*`, `arm-linux-gnueabihf-*`), `gdb-multiarch`, `patchelf` | Symbol/section inspection (`readelf`, `objdump`, `nm`, `strings`, `c++filt`) for Android ABIs |
| **Native `.so` / ELF** | `lief`, `pyelftools`, `capstone`, `unicorn` | Programmatic ELF parsing, disassembly, and lightweight CPU emulation for tracing obfuscated native routines |
| **APK / DEX / Deobfuscation** | **JADX 1.5.7** (`jadx --deobf`) | Java/Kotlin decompilation with built-in ProGuard/R8 identifier deobfuscation and source-name recovery |
| **APK / DEX / Deobfuscation** | **Apktool 3.0.3** (`apktool`) | Decodes `AndroidManifest.xml`, `resources.arsc`, smali disassembly, and extracts `lib/<abi>/*.so` |
| **APK / DEX / Deobfuscation** | **dex2jar 2.4** (`d2j-dex2jar`) + **CFR 0.152** (`cfr`) | Secondary Java decompiler pipeline when JADX hits obfuscated control-flow or `try/catch` edge cases |
| **APK / DEX / Deobfuscation** | `aapt`, `androguard` | Fast manifest/permission inspection and Python-driven DEX/APK querying |
| **BLE Captures & Crypto** | `tshark`, `pycryptodome`, `ripgrep` (`rg`), `jq` | Inspecting Android HCI `btsnoop_hci.log` captures and validating BLE packet checksums/encryption |

### Bundled Helper Commands

- **`re-unpack <app.apk> [out_dir]`** ([`scripts/re-unpack`](./scripts/re-unpack)):
  1. Unpacks resources, manifest, smali, and `lib/*/*.so` via `apktool d -f`.
  2. Decompiles & deobfuscates Java/Kotlin via `jadx --deobf --deobf-use-sourcename --rename-flags all --show-bad-code`.
  3. Scans all extracted `.so` libraries and writes a summary of exported JNI entrypoints (`Java_*`, `JNI_OnLoad`, `JNI_OnUnload`) to `native_summary.txt`.
- **`re-ghidra <binary.so> [out_dir] [function_regex] [project_name]`** ([`scripts/re-ghidra`](./scripts/re-ghidra)):
  - Runs Ghidra `analyzeHeadless` (persisting the project in `/ghidra_projects`) and executes [`scripts/ExportDecompiledC.java`](./scripts/ExportDecompiledC.java) to produce:
    - `decompiled.c` — C pseudocode for all (or regex-filtered) functions
    - `functions.txt` — address, byte size, and signature of every function
    - `jni_exports.txt` — exported symbols and JNI entrypoints
    - `strings.txt` — extracted string literals with addresses

---

## Quick Start

Run from `scripts/re_toolkit/` on any Docker host (local workstation or self-hosted Linux server):

```bash
cd scripts/re_toolkit

# Build the image and start the idle background container
docker compose up -d --build

# Open an interactive shell inside the container
docker compose exec re-toolkit bash
```

Optional environment variables in `.env` (or inline):

- `GHIDRA_MAXMEM` (default `8G`): maximum heap for Ghidra `analyzeHeadless`
- `JAVA_OPTS` (default `-Xmx8g`): JVM heap for `jadx`, `apktool`, and `cfr`

Directories mounted into the container (gitignored):

- `./workspace` → `/workspace` (drop target APKs, `.so` files, and `btsnoop_hci.log` captures here)
- `./ghidra_projects` → `/ghidra_projects` (persistent Ghidra analysis projects)

---

## Planned Workflow for Future Reverse Engineering

When onboarding a new Bluetooth health device into LocalVitals, follow this 5-step workflow:

### 1. Unpack & Deobfuscate the Companion APK
Place the vendor APK in `scripts/re_toolkit/workspace/` and unpack it:

```bash
docker compose exec re-toolkit re-unpack /workspace/vendor_app.apk
```

Outputs land in `/workspace/unpacked/vendor_app/`:
- `apktool/` — decoded `AndroidManifest.xml`, resources, smali, and `lib/<abi>/*.so`
- `jadx/` — deobfuscated Java/Kotlin source tree
- `native_summary.txt` — inventory of native `.so` libraries and JNI exports

### 2. Map BLE Services, Characteristics & Framing (Java/Kotlin Layer)
Search the `jadx/` output with `rg` for Bluetooth GATT entrypoints, UUIDs, and packet builders:

```bash
docker compose exec re-toolkit rg -n "BluetoothGatt|onCharacteristicChanged|setCharacteristicNotification|UUID\.fromString" /workspace/unpacked/vendor_app/jadx/sources
```

If a specific obfuscated class fails to decompile cleanly in JADX, convert the APK/DEX to a JAR and decompile that class with CFR:

```bash
docker compose exec re-toolkit d2j-dex2jar /workspace/vendor_app.apk -o /workspace/vendor_app.jar
docker compose exec re-toolkit cfr /workspace/vendor_app.jar --outputdir /workspace/cfr_out
```

### 3. Decompile Native `.so` Libraries (JNI / Crypto / Framing)
Many vendor SDKs hide BLE packet framing, CRC/checksums, or AES/XOR encryption inside native `lib/arm64-v8a/*.so` libraries. Check `native_summary.txt` for `Java_*` or `JNI_OnLoad` symbols, then run `re-ghidra`:

```bash
# Export only JNI entrypoints first (fast)
docker compose exec re-toolkit re-ghidra \
  /workspace/unpacked/vendor_app/apktool/lib/arm64-v8a/libble_sdk.so \
  /workspace/ghidra_out/libble_sdk_jni \
  "Java_|JNI_OnLoad"

# Or export all functions in the library
docker compose exec re-toolkit re-ghidra \
  /workspace/unpacked/vendor_app/apktool/lib/arm64-v8a/libble_sdk.so \
  /workspace/ghidra_out/libble_sdk_all
```

For deeper analysis (cross-references, dynamic `RegisterNatives` tables, or obfuscated byte transforms):
- Use **`pyghidra`** scripts against the persisted `/ghidra_projects/<project>` database without re-running full auto-analysis.
- Use **`unicorn`** + **`lief`** in Python to emulate isolated encoding/checksum functions on sample inputs and verify output vectors.

### 4. Cross-Check Against Live Android HCI Captures
Capture real device traffic via Android Developer Options (*Enable Bluetooth HCI snoop log*), place `btsnoop_hci.log` in `scripts/re_toolkit/workspace/`, and inspect ATT writes/notifications with `tshark`:

```bash
docker compose exec re-toolkit tshark -r /workspace/btsnoop_hci.log -Y "btatt" -T fields -e frame.number -e btatt.opcode -e btatt.handle -e btatt.value
```

Validate decrypted/decoded payloads against the protocol logic recovered in Steps 2–3 using Python (`pycryptodome`).

### 5. Write Clean-Room Spec & Implement LocalVitals Driver
1. Document the verified GATT UUIDs, packet framing, opcodes, scaling units, and anonymized test vectors in `docs/` (following the pattern of [`docs/bluetooth_spec.md`](../docs/bluetooth_spec.md)).
2. Implement the clean-room device driver (`DeviceDriverPort` per [`roadmap/device_digital_twin_architecture.md`](../roadmap/device_digital_twin_architecture.md)) with Virtual Digital Twin golden replay tests.
3. Keep all proprietary APKs, `.so` files, and Ghidra outputs strictly inside `scripts/re_toolkit/workspace/` and `scripts/re_toolkit/ghidra_projects/` (never committed).
