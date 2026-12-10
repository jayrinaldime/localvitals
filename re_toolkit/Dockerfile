FROM eclipse-temurin:25-jdk-noble

ENV DEBIAN_FRONTEND=noninteractive \
    GHIDRA_VERSION=12.2 \
    GHIDRA_BUILD=Ghidra_12.2_build \
    GHIDRA_DATE=20261016 \
    JADX_VERSION=1.5.7 \
    APKTOOL_VERSION=3.0.3 \
    DEX2JAR_VERSION=2.4 \
    CFR_VERSION=0.152 \
    GHIDRA_INSTALL_DIR=/opt/ghidra \
    RE_VENV=/opt/re-venv \
    PATH="/opt/re-venv/bin:/opt/ghidra:/opt/ghidra/support:/opt/jadx/bin:/opt/dex-tools:${PATH}"

# Core OS, ELF/ARM cross-binutils, Android AAPT, packet inspection (tshark), and search tools
RUN apt-get update && apt-get install -y --no-install-recommends \
        ca-certificates \
        curl \
        wget \
        git \
        unzip \
        zip \
        p7zip-full \
        file \
        patchelf \
        xxd \
        jq \
        tree \
        ripgrep \
        less \
        binutils \
        binutils-aarch64-linux-gnu \
        binutils-arm-linux-gnueabihf \
        gdb-multiarch \
        aapt \
        tshark \
        python3 \
        python3-venv \
        python3-pip \
        python3-dev \
        build-essential \
    && rm -rf /var/lib/apt/lists/*

# 1. Ghidra (native .so / ELF / ARM / ARM64 / x86 decompiler + headless analyzer)
RUN curl -fsSL -o /tmp/ghidra.zip \
        "https://github.com/NationalSecurityAgency/ghidra/releases/download/${GHIDRA_BUILD}/ghidra_${GHIDRA_VERSION}_PUBLIC_${GHIDRA_DATE}.zip" \
    && unzip -q /tmp/ghidra.zip -d /opt \
    && mv "/opt/ghidra_${GHIDRA_VERSION}_PUBLIC" /opt/ghidra \
    && rm -f /tmp/ghidra.zip

# 2. JADX (APK / DEX / Kotlin / Java decompiler + built-in deobfuscator)
RUN curl -fsSL -o /tmp/jadx.zip \
        "https://github.com/skylot/jadx/releases/download/v${JADX_VERSION}/jadx-${JADX_VERSION}.zip" \
    && mkdir -p /opt/jadx \
    && unzip -q /tmp/jadx.zip -d /opt/jadx \
    && chmod +x /opt/jadx/bin/* \
    && rm -f /tmp/jadx.zip

# 3. Apktool (APK resource decoding, AndroidManifest.xml, smali, native lib extraction)
RUN mkdir -p /opt/apktool \
    && curl -fsSL -o /opt/apktool/apktool.jar \
        "https://github.com/iBotPeaches/Apktool/releases/download/v${APKTOOL_VERSION}/apktool_${APKTOOL_VERSION}.jar" \
    && printf '#!/usr/bin/env bash\nexec java ${JAVA_OPTS:--Xmx4g} -jar /opt/apktool/apktool.jar "$@"\n' > /usr/local/bin/apktool \
    && chmod +x /usr/local/bin/apktool

# 4. dex2jar (DEX <-> JAR conversion for secondary Java decompilers)
RUN curl -fsSL -o /tmp/dex-tools.zip \
        "https://github.com/pxb1988/dex2jar/releases/download/v${DEX2JAR_VERSION}/dex-tools-v${DEX2JAR_VERSION}.zip" \
    && unzip -q /tmp/dex-tools.zip -d /opt \
    && mv "/opt/dex-tools-v${DEX2JAR_VERSION}" /opt/dex-tools \
    && chmod +x /opt/dex-tools/*.sh \
    && ln -sf /opt/dex-tools/d2j-dex2jar.sh /usr/local/bin/d2j-dex2jar \
    && rm -f /tmp/dex-tools.zip

# 5. CFR (secondary Java decompiler for heavily obfuscated control flow)
RUN mkdir -p /opt/cfr \
    && curl -fsSL -o /opt/cfr/cfr.jar \
        "https://github.com/leibnitz27/cfr/releases/download/${CFR_VERSION}/cfr-${CFR_VERSION}.jar" \
    && printf '#!/usr/bin/env bash\nexec java ${JAVA_OPTS:--Xmx4g} -jar /opt/cfr/cfr.jar "$@"\n' > /usr/local/bin/cfr \
    && chmod +x /usr/local/bin/cfr

# 6. Python 3 RE virtualenv (PyGhidra, LIEF, Capstone, Unicorn, Androguard, PyCryptodome)
RUN python3 -m venv "${RE_VENV}" \
    && "${RE_VENV}/bin/pip" install --no-cache-dir --upgrade pip wheel \
    && "${RE_VENV}/bin/pip" install --no-cache-dir --find-links /opt/ghidra/Ghidra/Features/PyGhidra/pypkg/dist pyghidra \
    && "${RE_VENV}/bin/pip" install --no-cache-dir \
        lief \
        pyelftools \
        capstone \
        unicorn \
        androguard \
        pycryptodome

# 7. Bundled Ghidra scripts and CLI helpers
COPY scripts/ExportDecompiledC.java /opt/re-scripts/ExportDecompiledC.java
COPY scripts/re-unpack /usr/local/bin/re-unpack
COPY scripts/re-ghidra /usr/local/bin/re-ghidra
RUN chmod +x /usr/local/bin/re-unpack /usr/local/bin/re-ghidra

WORKDIR /workspace

CMD ["sleep", "infinity"]
