package com.mozhi.reader.core.illustrationv2.host

/** No saved image scheme is currently selected, or the selected scheme no longer exists. */
class NoActiveImageSchemeException(message: String) : IllegalArgumentException(message)

/** The selected image scheme is not supported by the requested generation path. */
class UnsupportedImageSchemeException(message: String) : IllegalArgumentException(message)