package io.miret.etienne.registre.front.components

import io.miret.etienne.registre.common.passkey.Passkey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import react.*
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.ul
import web.http.*

val PassKeys = FC<Props>("PassKeys") {
  var passkeys by useState<List<Passkey>?>(null)
  var loadError by useState<Short?>(null)

  // Reports failures through loadError only: never throws (except on cancellation), so callers need no error handler.
  suspend fun loadPasskeys() {
    val response = try {
      fetch("/api/auth/users/@me/passkeys")
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      console.error(e)
      loadError = 600
      return
    }
    if (response.ok) {
      passkeys = try {
        Json.decodeFromString(response.text())
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        console.error(e)
        loadError = 601
        return
      }
      loadError = null
    } else {
      loadError = response.status
    }
  }

  useEffectOnce {
    MainScope().launch { loadPasskeys() }
  }

  h2 { +"Clés d’accès" }

  when {
    loadError != null -> p { +"Erreur $loadError lors du chargement des clés d’accès." }
    passkeys == null -> p { +"Chargement…" }
    passkeys!!.isEmpty() -> p { +"Aucune clé d’accès enregistrée." }
    else -> ul {
      passkeys!!.forEach { passkey ->
        li {
          key = Key(passkey.id)
          +"${passkey.name} — créée le ${passkey.createdAt}"
          passkey.lastUsedAt?.let { +" — dernière utilisation le $it" }
        }
      }
    }
  }
}
