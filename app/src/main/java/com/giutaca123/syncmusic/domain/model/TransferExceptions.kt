package com.giutaca123.syncmusic.domain.model

import java.io.IOException

open class TransferFatalException(message: String) : IOException(message)

class QuotaExceededException(message: String) : TransferFatalException(message)

class AuthExpiredException(message: String) : TransferFatalException(message)
