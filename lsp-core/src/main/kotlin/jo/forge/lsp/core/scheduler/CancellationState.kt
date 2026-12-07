package jo.forge.lsp.core.scheduler

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Le jeton d'annulation coopérative (§8) : le travail VÉRIFIE lui-même
 * l'état — jamais d'interruption brutale de fil. Une requête annulée
 * achève sa réponse en erreur LSP `-32800 RequestCancelled`.
 */
public class CancellationState public constructor() {

    private val cancelledFlag = AtomicBoolean(false)

    /** Vrai dès que `$/cancelRequest` a visé cette requête. */
    public val isCancelled: Boolean
        get() = cancelledFlag.get()

    /** Marque annulé. Idempotent. */
    public fun cancel() {
        cancelledFlag.set(true)
    }

    /** Lève [RequestCancelledException] si annulé — à appeler aux points de coupure du travail. */
    public fun throwIfCancelled() {
        if (cancelledFlag.get()) throw RequestCancelledException()
    }
}

/** L'exception coopérative : traduite en réponse LSP `-32800` par le serveur. */
public class RequestCancelledException public constructor(
    public val messageClair: String = "requête annulée par le client",
) : RuntimeException(messageClair)
