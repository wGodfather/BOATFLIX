package com.nuvio.app.features.player

import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.v151_sec_certificate_invalid
import org.jetbrains.compose.resources.getString

/** True when the server's certificate itself was refused, not for any other failed secure connection. */
internal fun isCertificateError(error: Throwable): Boolean =
    generateSequence(error) { it.cause }.take(10).any { cause ->
        cause is CertificateException || cause is CertPathValidatorException || cause is SSLPeerUnverifiedException
    }

/** The text for a playback [error] caused by the server's certificate; null for every other error. */
internal fun certificateErrorMessageOrNull(error: Throwable): String? =
    if (isCertificateError(error)) runBlocking { getString(Res.string.v151_sec_certificate_invalid) } else null
