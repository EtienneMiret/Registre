package io.miret.etienne.registre.front.lib

import js.buffer.ArrayBuffer
import js.typedarrays.*

fun encodeToBase64Url(buffer: ArrayBuffer): String = Uint8Array(buffer)
  .toBase64(ToBase64Options(
    alphabet = Alphabet.base64url,
    omitPadding = true,
  ))

fun decodeFromBase64Url(base64Url: String): ArrayBuffer {
  return Uint8Array.fromBase64(base64Url, FromBase64Options(
    alphabet = Alphabet.base64url,
  )).buffer
}
