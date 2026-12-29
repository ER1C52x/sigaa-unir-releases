package br.unir.sigaa.sdk

/**
 * Hierarquia de exceções tipadas do SIGAA UNIR SDK.
 */
sealed class SigaaException(message: String, cause: Throwable? = null) : Exception(message, cause)

class SigaaAuthException(message: String, cause: Throwable? = null) : SigaaException(message, cause)

class SigaaSessionExpiredException(message: String = "Sessão do SIGAA expirada.") : SigaaException(message)

class SigaaNavigationException(message: String, cause: Throwable? = null) : SigaaException(message, cause)

class SigaaNetworkException(message: String, cause: Throwable? = null) : SigaaException(message, cause)

class SigaaParseException(message: String, cause: Throwable? = null) : SigaaException(message, cause)
