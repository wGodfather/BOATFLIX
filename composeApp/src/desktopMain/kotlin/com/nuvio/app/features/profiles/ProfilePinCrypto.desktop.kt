package com.nuvio.app.features.profiles

import java.security.MessageDigest
import java.util.HexFormat

internal actual object ProfilePinCrypto {
    actual fun sha256Hex(value: String): String =
        HexFormat.of().formatHex(
            MessageDigest
                .getInstance("SHA-256")
                .digest(value.toByteArray(Charsets.UTF_8)),
        )
}
