package com.nuvio.app.core.format

/** Time of day in the device's own time zone and format, such as "23:41". */
expect fun formatLocalTime(epochMs: Long): String
