package com.example.mpfor200.server

import com.example.mpfor200.agent.consent.AgentPageAdmission
import com.example.mpfor200.agent.consent.AgentPageNotice
import com.example.mpfor200.agent.consent.ConsentAuthInvalidationLease
import com.example.mpfor200.agent.consent.ConsentAuthProvider
import com.example.mpfor200.agent.consent.ConsentAuthSnapshot
import com.example.mpfor200.agent.consent.ConsentPageProvider
import com.example.mpfor200.agent.consent.RemoteConsentTransport
import com.example.mpfor200.agent.consent.RemoteImageConsentGate
import com.example.mpfor200.agent.consent.RemoteImageUrlPolicy
import com.example.mpfor200.screens.ai.ConsentPageController
import com.example.mpfor200.screens.ai.ConsentPageRuntime
import com.example.mpfor200.screens.ai.ConsentPageRuntimeFactory
import com.example.mpfor200.tools.UserManager
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI
import java.util.concurrent.CancellationException

/**
 * The configured Retrofit URL is the only source of trust, not a response URL, the
 * legacy display-image resolver, or an independently configurable image host. Keep
 * Retrofit's actual base/path unchanged; only derive the public-image origin.
 *
 * Validate the original configuration too: an HTTP URL parser can normalize an
 * explicit empty user-info field or trim whitespace before returning its HttpUrl.
 */
internal fun configuredConsentOrigin(configuredBase: String, actualBase: HttpUrl): String? {
    if (configuredBase.isEmpty() || configuredBase.any { it.isWhitespace() || it.isISOControl() })
        return null
    val original = try { URI(configuredBase) } catch (_: Exception) { return null }
    if (!original.isAbsolute || original.rawAuthority == null || original.host == null ||
        original.rawUserInfo != null || original.rawQuery != null || original.rawFragment != null ||
        configuredBase.toHttpUrlOrNull() != actualBase ||
        actualBase.encodedUsername.isNotEmpty() || actualBase.encodedPassword.isNotEmpty() ||
        actualBase.encodedQuery != null || actualBase.encodedFragment != null ||
        !actualBase.encodedPath.endsWith("/")) return null
    return actualBase.newBuilder().encodedPath("/").build().toString().removeSuffix("/")
}

/**
 * Internal composition seam for the page's existing runtime contract.
 * No authority is stored by the factory itself. Every open must bind the exact
 * independently published current identity and its one-way invalidation lease;
 * a runtime's transport may never adopt a different authority object.
 *
 * The injected form exists for JVM fake tests. Production constructs it only
 * through ApiClient's fixed page-composition entrypoint; that entrypoint exposes neither
 * the factory nor its dependencies to a page, and private consentWire stays private.
 */
internal class ConsentSessionFactory private constructor(
    private val origin: String,
    private val readAuthority: ConsentAuthProvider,
    private val bindLease: (ConsentAuthSnapshot) -> ConsentAuthInvalidationLease?,
    private val getWire: () -> ConsentWirePort,
    private val offline: () -> Boolean,
    private val readNotice: () -> AgentPageNotice?
) : ConsentPageRuntimeFactory {

    override fun currentAuthority(): ConsentAuthSnapshot? = try {
        readAuthority.current()
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        null
    }

    override fun currentNotice(): AgentPageNotice? = try {
        readNotice()
    } catch (cancel: CancellationException) { throw cancel }
    catch (_: Exception) { null }

    override fun open(expectedExact: ConsentAuthSnapshot, page: ConsentPageProvider): ConsentPageRuntime? {
        return try {
            if (currentAuthority() !== expectedExact) return null
            val lease = bindLease(expectedExact) ?: return null

            // Current identity and this runtime's lease are both necessary, even if a
            // subsequent auth event publishes equal fields. Only the captured object
            // escapes this provider; it cannot acquire an unrelated new token or epoch.
            val boundAuthority = ConsentAuthProvider {
                if (lease.isRevoked()) null
                else expectedExact.takeIf {
                    currentAuthority() === expectedExact && !lease.isRevoked()
                }
            }
            if (boundAuthority.current() !== expectedExact) return null

            val gate = RemoteImageConsentGate(RemoteImageUrlPolicy(origin))
            val wire = getWire() // constructing the narrow Retrofit adapter does not issue a request
            if (boundAuthority.current() !== expectedExact) {
                gate.invalidate()
                return null
            }
            val transport = RemoteConsentTransport(gate,boundAuthority,page,wire) { offline() }
            if (boundAuthority.current() !== expectedExact) {
                gate.invalidate()
                return null
            }
            ConsentPageRuntime(expectedExact,lease,gate,transport)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        /** Pure injected constructor: no identity read, lease bind, wire creation, filesystem or HTTP. */
        internal fun compose(
            configuredBase: String, actualBase: HttpUrl,
            authority: ConsentAuthProvider,
            lease: (ConsentAuthSnapshot) -> ConsentAuthInvalidationLease?,
            wire: () -> ConsentWirePort,
            offline: () -> Boolean,
            notice: () -> AgentPageNotice?
        ): ConsentSessionFactory? {
            val origin = configuredConsentOrigin(configuredBase,actualBase) ?: return null
            return try {
                // Reject unsupported origin configuration before making a controller.
                RemoteImageUrlPolicy(origin)
                ConsentSessionFactory(origin,authority,lease,wire,offline,notice)
            } catch (_: IllegalArgumentException) {
                null
            }
        }

        /** Production composition from the actual Agent page lifecycle. No task files,
         * login, profile, network, raw identity or caller-supplied notice provider. */
        internal fun openProduction(
            admission: AgentPageAdmission,
            pageOwner: Any,
            configuredBase: String,
            actualBase: () -> HttpUrl,
            privateWire: () -> ConsentWirePort,
            offline: () -> Boolean
        ): ConsentPageController? {
            return try {
                val factory = compose(
                    configuredBase,actualBase(),
                    ConsentAuthProvider { UserManager.consentAuthSnapshot() },
                    { expected -> UserManager.consentAuthInvalidationLease(expected) },
                    privateWire,offline,
                    { UserManager.consentAuthNoticeNow().let { AgentPageNotice(it,it.sequence,it.terminal) } }
                ) ?: return null
                // No admission is acquired at construction. Q will re-observe the actual
                // UserManager notice/verified authority and the exact real page epoch.
                ConsentPageController(factory,admission,pageOwner)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            }
        }
    }
}
