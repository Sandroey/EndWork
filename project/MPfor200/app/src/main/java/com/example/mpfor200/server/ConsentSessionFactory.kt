package com.example.mpfor200.server

import android.content.Context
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
import com.example.mpfor200.screens.localtask.LocalTaskUiIndex
import com.example.mpfor200.tools.UserManager
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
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
 * through ApiClient's fixed Context entrypoint; that entrypoint exposes neither
 * the factory nor its dependencies to a page, and private consentWire stays private.
 */
internal class ConsentSessionFactory private constructor(
    private val origin: String,
    private val readAuthority: ConsentAuthProvider,
    private val bindLease: (ConsentAuthSnapshot) -> ConsentAuthInvalidationLease?,
    private val getWire: () -> ConsentWirePort,
    private val offline: () -> Boolean
) : ConsentPageRuntimeFactory {

    override fun currentAuthority(): ConsentAuthSnapshot? = try {
        readAuthority.current()
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        null
    }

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
            offline: () -> Boolean
        ): ConsentSessionFactory? {
            val origin = configuredConsentOrigin(configuredBase,actualBase) ?: return null
            return try {
                // Reject unsupported origin configuration before making a controller.
                RemoteImageUrlPolicy(origin)
                ConsentSessionFactory(origin,authority,lease,wire,offline)
            } catch (_: IllegalArgumentException) {
                null
            }
        }

        /**
         * Production composition, called only from the trusted ApiClient entrypoint.
         * No login, restore, profile request, pointer creation/write, or API invocation.
         * A guest/unverified authority still gets a controller, but Q rejects its proposal.
         * Q owns the actual phase pointer leases and the stable published page scope.
         */
        internal fun openProduction(
            context: Context,
            configuredBase: String,
            actualBase: () -> HttpUrl,
            privateWire: () -> ConsentWirePort,
            offline: () -> Boolean
        ): ConsentPageController? {
            return try {
                val app = context.applicationContext ?: return null
                val factory = compose(
                    configuredBase,actualBase(),
                    ConsentAuthProvider { UserManager.consentAuthSnapshot() },
                    { expected -> UserManager.consentAuthInvalidationLease(expected) },
                    privateWire,offline
                ) ?: return null
                // Exact same app-private root as localTaskUiGateway and the task store.
                // Construct the index only. Q reads/acquires the inactive lease when
                // proposing and verifies it again before each actual dispatch phase.
                val privateRoot: File? = app.noBackupFilesDir
                if (privateRoot == null || !privateRoot.isAbsolute) return null
                val index = LocalTaskUiIndex(File(privateRoot,"photo_tasks/v1"))
                ConsentPageController(factory,index)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            }
        }
    }
}
