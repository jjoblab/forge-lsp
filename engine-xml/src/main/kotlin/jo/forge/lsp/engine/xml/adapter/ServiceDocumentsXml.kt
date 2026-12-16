// L'ADAPTATEUR protocole du moteur XML (lot L5, ADR 0007) : la chirurgie
// de `XmlLanguageServer` de code-lsp (lsp-xml/moteur, server/) — le cycle
// de vie (initialize/shutdown/gardes I2-I3) et le régime figé (moteur
// autonome nourri à initialize par classpathFactory) sont RETIRÉS (le
// protocole vit dans lsp-core, le modèle nourrit le moteur par
// instantanés) ; ce qui reste EST l'adaptateur : la façade de documents
// et d'espace de travail au-dessus de la session neutre, la conversion
// décalages ↔ positions LSP (UTF-16) et la publication débouncée des
// diagnostics. Même chirurgie que `ServiceDocumentsJava` (L4).
//
// ÉCART ASSUMÉ (consigné ADR 0007, amendement L5) : le serveur lsp-core
// annonce `textDocumentSync: Incremental` (il en est maître) alors que
// `lspxml` d'origine annonçait `Full` — l'adaptateur APPLIQUE donc les
// changements INCRÉMENTAUX (plage) à son miroir au lieu d'ignorer les
// plages : le comportement plein texte est identique, les clients
// conformes à l'annonce Incremental sont servis correctement.
package jo.forge.lsp.engine.xml.adapter

import jo.forge.lsp.engine.xml.api.QuickfixXml
import jo.forge.lsp.engine.xml.api.DiagnosticXml
import jo.forge.lsp.engine.xml.api.LocationXml
import jo.forge.lsp.engine.xml.api.KindCompletionXml
import jo.forge.lsp.engine.xml.api.KindHighlightingXml
import jo.forge.lsp.engine.xml.api.KindSymbolXml
import jo.forge.lsp.engine.xml.api.PhaseIndexationXml
import jo.forge.lsp.engine.xml.api.XmlLanguageEngine
import jo.forge.lsp.engine.xml.api.XmlLanguageSession
import jo.forge.lsp.engine.xml.api.SeverityXml
import jo.forge.lsp.engine.xml.api.SymbolDocumentXml
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import org.eclipse.lsp4j.CodeAction
import org.eclipse.lsp4j.CodeActionKind
import org.eclipse.lsp4j.CodeActionParams
import org.eclipse.lsp4j.Color
import org.eclipse.lsp4j.ColorInformation
import org.eclipse.lsp4j.ColorPresentation
import org.eclipse.lsp4j.ColorPresentationParams
import org.eclipse.lsp4j.Command
import org.eclipse.lsp4j.CompletionItem
import org.eclipse.lsp4j.CompletionItemKind
import org.eclipse.lsp4j.CompletionList
import org.eclipse.lsp4j.InsertTextFormat
import org.eclipse.lsp4j.CompletionParams
import org.eclipse.lsp4j.Diagnostic
import org.eclipse.lsp4j.DefinitionParams
import org.eclipse.lsp4j.DiagnosticSeverity
import org.eclipse.lsp4j.DidChangeTextDocumentParams
import org.eclipse.lsp4j.DidChangeWatchedFilesParams
import org.eclipse.lsp4j.DidCloseTextDocumentParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.DidSaveTextDocumentParams
import org.eclipse.lsp4j.DocumentColorParams
import org.eclipse.lsp4j.DocumentHighlight
import org.eclipse.lsp4j.DocumentHighlightParams
import org.eclipse.lsp4j.DocumentHighlightKind
import org.eclipse.lsp4j.DocumentSymbol
import org.eclipse.lsp4j.SymbolInformation
import org.eclipse.lsp4j.FoldingRange
import org.eclipse.lsp4j.FoldingRangeRequestParams
import org.eclipse.lsp4j.Hover
import org.eclipse.lsp4j.HoverParams
import org.eclipse.lsp4j.Location
import org.eclipse.lsp4j.LocationLink
import org.eclipse.lsp4j.MarkupContent
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.PrepareRenameParams
import org.eclipse.lsp4j.PrepareRenameResult
import org.eclipse.lsp4j.PrepareRenameDefaultBehavior
import org.eclipse.lsp4j.PublishDiagnosticsParams
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.ReferenceParams
import org.eclipse.lsp4j.RenameOptions
import org.eclipse.lsp4j.RenameParams
import org.eclipse.lsp4j.SelectionRange
import org.eclipse.lsp4j.SelectionRangeParams
import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.SymbolKind
import org.eclipse.lsp4j.TextEdit
import org.eclipse.lsp4j.WorkspaceEdit
import org.eclipse.lsp4j.jsonrpc.messages.Either
import org.eclipse.lsp4j.jsonrpc.messages.Either3
import org.eclipse.lsp4j.services.LanguageClient
import org.eclipse.lsp4j.services.TextDocumentService
import org.eclipse.lsp4j.services.WorkspaceService

/** Latence de débogage des diagnostics (ms) — miroir du patron des serveurs frères. */
private const val DIAGNOSTICS_DEBOUNCE_MS: Long = 100

/**
 * La façade de documents du moteur XML (ADR 0007) : l'implémentation de
 * [TextDocumentService] et [WorkspaceService] au-dessus d'une SESSION du
 * moteur ([XmlLanguageSession]), possédée par [EngineXml].
 *
 * **Synchronisation** : le miroir des documents ouverts
 * ([openDocument]/[changeDocument]/[closeDocument]) maintient le texte
 * pour la conversion décalages ↔ positions LSP (le moteur parle en
 * DÉCALAGES, le protocole en lignes/colonnes UTF-16) ; les publications
 * de diagnostics partent DÉBOUNCÉES (100 ms par URI) sur le canal client.
 *
 * **Installation** : `connect(client)` → `installer()` (la session est
 * créée ici, branchée sur l'état partagé du moteur déjà nourri par
 * `EngineXml.onSnapshot`) — une seule fois par connexion ; `fermer()`
 * au shutdown. Les notifications hors installation sont ignorées
 * (miroir des gardes d'origine, la fenêtre protocolaire étant propriété
 * de lsp-core).
 *
 * Reprise intégrale des méthodes de documents et d'espace de travail
 * (complétion, survol, définitions, références, surlignage, symboles,
 * pliage, formatage, sélection, édition liée, renommage borné, actions
 * de code, couleurs) : la spécification de comportement est la suite de
 * tests de code-lsp (§3) — la couche protocole d'origine vivait dans
 * `server/XmlLanguageServer.kt` (retirée du portage mécanique).
 */
public class ServiceDocumentsXml(
    private val engine: XmlLanguageEngine,
) : TextDocumentService, WorkspaceService {

    /** La session du moteur (créée à l'installation, fermée à l'arrêt). */
    @Volatile
    private var session: XmlLanguageSession? = null

    /** Le client LSP (branché par EngineXml — `connect`). */
    @Volatile
    private var client: LanguageClient? = null

    /** L'adaptateur est-il installé (installer() appelé) ? */
    private var installe = false

    /** Les documents ouverts : miroir du texte + index de lignes + version. */
    private val documents = ConcurrentHashMap<String, OpenDocument>()

    /** Index de lignes des fichiers CIBLES (définitions/usages hors documents ouverts). */
    private val foreignIndexes = ConcurrentHashMap<String, LineIndex>()

    /** Le planificateur des publications débouncées de diagnostics. */
    private val scheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "forge-lsp-xml-diagnostics").apply { isDaemon = true }
    }

    /**
     * La capacité client de PROGRESSION (lot L16) : posée à
     * l'initialize (window.workDoneProgress) — sans elle, le passage
     * d'indexation reste silencieux (le client n'a rien demandé).
     */
    @Volatile
    internal var capaciteProgression: Boolean = false

    /** Le jeton du travail d'indexation en cours (null : aucun). */
    @Volatile
    private var jetonProgression: String? = null

    /** Le dernier pourcentage signalé (le throttle naturel des comptes rendus). */
    @Volatile
    private var dernierPourcentage: Int = -1

    /** Les publications en attente (une par URI, remplacée à chaque frappe). */
    private val pendingPublications = ConcurrentHashMap<String, ScheduledFuture<*>>()

    /** La session vivante (sonde des tests d'assemblage — null avant installation). */
    public fun sessionLive(): XmlLanguageSession? = session

    /**
     * Branche le client LSP (appelé par EngineXml.connect, lui-même branché
     * par le lanceur lsp-core — ADR 0007) : publications, messages.
     */
    public fun connect(remoteProxy: LanguageClient) {
        client = remoteProxy
    }

    /**
     * L'INSTALLATION : la session de langue est créée ICI (branchée sur
     * l'état partagé du moteur — index des ressources et catalogue
     * plateforme nourris par `EngineXml.onSnapshot`, qui peut arriver
     * avant OU après : l'état est partagé par référence). Appelé par
     * EngineXml APRÈS connect(client) — une seule fois par connexion.
     */
    public fun installer() {
        check(!installe) { "l'adaptateur est déjà installé" }
        session = engine.createSession()
        installe = true
    }

    /** L'arrêt de l'adaptateur (miroir d'exit(), sans le cycle de vie). */
    public fun fermer() {
        pendingPublications.values.forEach { it.cancel(false) }
        pendingPublications.clear()
        scheduler.shutdownNow()
        runCatching { session?.close() }
        session = null
        installe = false
    }

    /**
     * REPUBLICATION des documents OUVERTS (LIVE-REPUBLISH, miroir du
     * publicateur Java) : appelé par [EngineXml] quand un passage
     * d'indexation ABOUTIT (le modèle a remplacé l'état partagé APRÈS
     * des didOpen éventuels — les diagnostics des tampons ouverts
     * suivent, dans la fenêtre du debounce).
     */
    public fun republierDocumentsOuverts() {
        if (!installe) return
        documents.keys.forEach(::scheduleDiagnostics)
    }

    /**
     * SIGNALE UNE PHASE D'INDEXATION au client (`$/progress` — lot L16,
     * miroir du préchauffage Java et de la passe Kotlin) : la naissance
     * à la première CONSTRUCTION, un compte rendu par CHANGEMENT de
     * pourcentage, la fin à PRET/PARTIAL. SILENCIEUX sans capacité et
     * sous runCatching : la progression est un GAIN, jamais un devoir.
     *
     * @param evenement l'événement du passage d'indexation du moteur.
     */
    internal fun signalerProgressionIndexation(evenement: jo.forge.lsp.engine.xml.api.EventIndexationXml) {
        if (!capaciteProgression) return
        val clientLSP = client ?: return
        try {
            when (evenement.phase) {
                PhaseIndexationXml.CONSTRUCTION -> {
                    if (jetonProgression == null) {
                        val token = "forge-lsp-xml-indexation-${System.nanoTime()}"
                        runCatching {
                            clientLSP.createProgress(
                                org.eclipse.lsp4j.WorkDoneProgressCreateParams(
                                    org.eclipse.lsp4j.jsonrpc.messages.Either.forLeft(token),
                                ),
                            ).get(2, java.util.concurrent.TimeUnit.SECONDS)
                        }.onFailure { return }
                        jetonProgression = token
                        dernierPourcentage = -1
                        val naissance = org.eclipse.lsp4j.WorkDoneProgressBegin()
                        naissance.title = "Indexation XML"
                        naissance.cancellable = false
                        clientLSP.notifyProgress(
                            org.eclipse.lsp4j.ProgressParams(
                                org.eclipse.lsp4j.jsonrpc.messages.Either.forLeft(token),
                                org.eclipse.lsp4j.jsonrpc.messages.Either.forLeft(naissance),
                            ),
                        )
                    }
                    val total = evenement.total
                    if (total > 0) {
                        val pourcentage = evenement.faits * 100 / total
                        if (pourcentage != dernierPourcentage) {
                            dernierPourcentage = pourcentage
                            val compteRendu = org.eclipse.lsp4j.WorkDoneProgressReport()
                            compteRendu.percentage = pourcentage
                            compteRendu.message = "Ressources ${evenement.faits}/$total"
                            clientLSP.notifyProgress(
                                org.eclipse.lsp4j.ProgressParams(
                                    org.eclipse.lsp4j.jsonrpc.messages.Either.forLeft(jetonProgression),
                                    org.eclipse.lsp4j.jsonrpc.messages.Either.forLeft(compteRendu),
                                ),
                            )
                        }
                    }
                }
                PhaseIndexationXml.PRET, PhaseIndexationXml.PARTIAL -> {
                    jetonProgression?.let { token ->
                        clientLSP.notifyProgress(
                            org.eclipse.lsp4j.ProgressParams(
                                org.eclipse.lsp4j.jsonrpc.messages.Either.forLeft(token),
                                org.eclipse.lsp4j.jsonrpc.messages.Either.forLeft(
                                    org.eclipse.lsp4j.WorkDoneProgressEnd(),
                                ),
                            ),
                        )
                    }
                    jetonProgression = null
                    dernierPourcentage = -1
                }
                PhaseIndexationXml.INITIAL, PhaseIndexationXml.ERROR -> Unit
            }
        } catch (_: Exception) {
            // la progression est un GAIN, jamais un devoir : le jeton se
            // range, le passage continue sans elle
            jetonProgression = null
            dernierPourcentage = -1
        }
    }

    // ----------------------------------------------------------------- //
    // Synchronisation des documents (plein texte + plages) + diagnostics
    // ----------------------------------------------------------------- //

    override fun didOpen(params: DidOpenTextDocumentParams) {
        if (!installe) return // notification hors installation : ignorée
        val document = params.textDocument
        documents[document.uri] = OpenDocument(document.text, document.version.toLong())
        session?.openDocument(document.uri, document.text)
        scheduleDiagnostics(document.uri)
    }

    override fun didChange(params: DidChangeTextDocumentParams) {
        if (!installe) return
        val uri = params.textDocument.uri
        val actuel = documents[uri] ?: return
        var text = actuel.text
        for (changement in params.contentChanges) {
            val plage = changement.range
            if (plage == null) {
                // Sync PLEIN TEXTE : le changement porte le document entier
                // (le contrat historique d'origine).
                text = changement.text
            } else {
                // Sync INCREMENTALE : l'annonce du serveur (Incremental,
                // lsp-core en est maître) oblige à APPLIQUER la plage —
                // l'écart assumé du portage (KDoc de classe).
                text = appliquerPlage(actuel.index, text, plage, changement.text)
            }
        }
        documents[uri] = OpenDocument(text, params.textDocument.version.toLong())
        session?.modifierDocument(uri, text)
        scheduleDiagnostics(uri)
    }

    /** Applique un changement à plage sur le miroir (unités UTF-16). */
    private fun appliquerPlage(
        index: LineIndex,
        text: String,
        plage: Range,
        nouveau: String,
    ): String {
        val debut = index.offsetOf(plage.start)
        val fin = index.offsetOf(plage.end).coerceAtLeast(debut)
        return StringBuilder(text).replace(debut, fin, nouveau).toString()
    }

    override fun didSave(params: DidSaveTextDocumentParams) {
        // La fraîcheur repose sur didChange (plein texte) ; didSave est
        // muet, miroir des serveurs frères (I4).
    }

    override fun didClose(params: DidCloseTextDocumentParams) {
        if (!installe) return
        val uri = params.textDocument.uri
        documents.remove(uri)
        foreignIndexes.remove(uri)
        session?.closeDocument(uri)
        // Nettoyage honnête des marqueurs du client (publication vide).
        client?.publishDiagnostics(PublishDiagnosticsParams(uri, emptyList()))
    }

    override fun didChangeConfiguration(params: org.eclipse.lsp4j.DidChangeConfigurationParams) {
        // Aucune configuration d'espace consommée : silence (miroir des
        // serveurs frères).
    }

    override fun didChangeWatchedFiles(params: DidChangeWatchedFilesParams) {
        if (!installe) return
        // Les index des fichiers hors éditeur sont PÉRIMÉS ; l'index des
        // RESSOURCES du moteur est re-scanné (delta mtime) puis les
        // documents ouverts sont republiés (une ressource créée hors
        // éditeur devient visible).
        params.changes.forEach { change ->
            val uri = change.uri
            if (documents[uri] == null) foreignIndexes.remove(uri)
        }
        session?.refreshSources()
        documents.keys.forEach(::scheduleDiagnostics)
    }

    // ----------------------------------------------------------------- //
    // Complétion, survol, définitions, références
    // ----------------------------------------------------------------- //

    override fun completion(position: CompletionParams): CompletableFuture<Either<List<CompletionItem>, CompletionList>> {
        val uri = position.textDocument.uri
        val offset = offsetOf(uri, position.position)
        val proposals = session?.completion(uri, offset) ?: emptyList()
        val items = proposals.map { proposal ->
            CompletionItem().apply {
                label = proposal.label
                kind = completionKindOf(proposal.kind)
                proposal.detail?.let { detail = it }
                sortText = proposal.textTri
                // filterText STRICTEMENT ÉGAL au libellé (miroir I12
                // Java, chantier F Kotlin — l'hôte filtre sur lui).
                filterText = proposal.label
                // LE CHANTIER PLAGES du plan de parité XML : la plage du
                // JETON PARTIEL sous le caret (le deux-points
                // `android:te`, la barre `@string/ho` y vivent ENTIERS
                // — la frontière de mot de l'hôte les couperait)
                // devient le TextEdit LSP du remplacement ; l'insertion
                // propre (l'attribut `nom=""` au gabarit `$0`, la
                // déclaration xmlns ENTIÈRE) y voyage.
                val range = proposal.rangeReplacement
                if (range != null) {
                    textEdit = org.eclipse.lsp4j.jsonrpc.messages.Either.forLeft(
                        editOf(uri, range.start, range.end, proposal.textInsertion ?: proposal.label),
                    )
                } else if (proposal.textInsertion != null) {
                    insertText = proposal.textInsertion
                }
                if (proposal.textInsertion != null && proposal.textInsertion.contains("$")) {
                    insertTextFormat = InsertTextFormat.Snippet
                }
                // LES CARACTÈRES DE VALIDATION (commitCharacters du
                // protocole — la frappe du caractère POSE le candidat
                // retenu, le caractère se tape après lui) : la BALISE se
                // valide par son ESPACE d'attributs, sa fermeture `>`
                // et son auto-fermeture `/` ; la VALEUR d'énumération
                // et la RÉFÉRENCE par leur guillemet FERMANT (l'hôte y
                // SAUTE le fermant déjà présent) ; le FANION aussi par
                // sa barre de COMBINAISON (`center|` continue) ;
                // l'ATTRIBUT ne se valide par AUCUN caractère (son
                // insertion pose déjà `=""` — le `=` frappé doublerait).
                commitCharacters = when (proposal.kind) {
                    KindCompletionXml.BALISE,
                    KindCompletionXml.ENTRY_VALUES,
                    -> listOf(" ", ">", "/")
                    KindCompletionXml.VALUE_ENUM,
                    KindCompletionXml.REFERENCE,
                    KindCompletionXml.STYLE,
                    -> listOf("\"")
                    KindCompletionXml.VALUE_FANION -> listOf("\"", "|")
                    KindCompletionXml.ATTRIBUTE -> null
                }
            }
        }
        return CompletableFuture.completedFuture(
            Either.forRight<List<CompletionItem>, CompletionList>(CompletionList(false, items)),
        )
    }

    override fun resolveCompletionItem(unresolved: CompletionItem): CompletableFuture<CompletionItem> {
        // Aucun enrichissement serveur (resolveProvider NON annoncé) :
        // l'item voyage tel quel.
        return CompletableFuture.completedFuture(unresolved)
    }

    override fun hover(params: HoverParams): CompletableFuture<Hover> {
        val uri = params.textDocument.uri
        val content = session?.hover(uri, offsetOf(uri, params.position))
            ?: return CompletableFuture.completedFuture(null)
        val markup = MarkupContent()
        markup.kind = "plaintext"
        markup.value = content.value
        val hover = Hover()
        // Hover.contents : Either<String, Either<List<Either<String, MarkedString>>, MarkupContent>>.
        // contents : Either<List<Either<String, MarkedString>>, MarkupContent> — forme MarkupContent.
        hover.contents = Either.forRight<List<Either<String, org.eclipse.lsp4j.MarkedString>>, MarkupContent>(markup)
        return CompletableFuture.completedFuture(hover)
    }

    override fun definition(params: DefinitionParams): CompletableFuture<Either<List<Location>, List<LocationLink>>> {
        val uri = params.textDocument.uri
        val places = session?.definitions(uri, offsetOf(uri, params.position)) ?: emptyList()
        return CompletableFuture.completedFuture(Either.forLeft(places.map(::locationOf)))
    }

    override fun references(params: ReferenceParams): CompletableFuture<List<Location>> {
        val uri = params.textDocument.uri
        val places = session?.references(
            uri,
            offsetOf(uri, params.position),
            params.context.isIncludeDeclaration,
        ) ?: emptyList()
        return CompletableFuture.completedFuture(places.map(::locationOf))
    }

    override fun documentHighlight(params: DocumentHighlightParams): CompletableFuture<List<DocumentHighlight>> {
        val uri = params.textDocument.uri
        val highlights = session?.highlightsDocument(uri, offsetOf(uri, params.position)) ?: emptyList()
        return CompletableFuture.completedFuture(
            highlights.map { highlight ->
                DocumentHighlight(
                    rangeOf(uri, highlight.start, highlight.end),
                    when (highlight.kind) {
                        KindHighlightingXml.READ -> DocumentHighlightKind.Read
                        KindHighlightingXml.WRITE -> DocumentHighlightKind.Write
                    },
                )
            },
        )
    }

    // ----------------------------------------------------------------- //
    // Symboles, pliage, formatage, sélection, édition liée
    // ----------------------------------------------------------------- //

    override fun documentSymbol(params: org.eclipse.lsp4j.DocumentSymbolParams): CompletableFuture<List<Either<SymbolInformation, DocumentSymbol>>> {
        val uri = params.textDocument.uri
        val symbols = session?.symbolsDocument(uri) ?: emptyList()
        return CompletableFuture.completedFuture(
            symbols.map { Either.forRight<SymbolInformation, DocumentSymbol>(symbolOf(uri, it)) },
        )
    }

    override fun foldingRange(params: FoldingRangeRequestParams): CompletableFuture<List<FoldingRange>> {
        val uri = params.textDocument.uri
        val ranges = session?.rangesPliables(uri) ?: emptyList()
        return CompletableFuture.completedFuture(
            ranges.map { foldable ->
                val start = positionOf(uri, foldable.start)
                val end = positionOf(uri, foldable.end)
                FoldingRange(start.line, end.line)
            },
        )
    }

    override fun formatting(params: org.eclipse.lsp4j.DocumentFormattingParams): CompletableFuture<List<TextEdit>> {
        val uri = params.textDocument.uri
        val edits = session?.formatter(uri, params.options.tabSize) ?: emptyList()
        return CompletableFuture.completedFuture(edits.map { editOf(uri, it.start, it.end, it.text) })
    }

    override fun rangeFormatting(params: org.eclipse.lsp4j.DocumentRangeFormattingParams): CompletableFuture<List<TextEdit>> {
        val uri = params.textDocument.uri
        val start = offsetOf(uri, params.range.start)
        val end = offsetOf(uri, params.range.end)
        val edits = session?.formatter(uri, start, end, params.options.tabSize) ?: emptyList()
        return CompletableFuture.completedFuture(edits.map { editOf(uri, it.start, it.end, it.text) })
    }

    override fun selectionRange(params: SelectionRangeParams): CompletableFuture<List<SelectionRange>> {
        val uri = params.textDocument.uri
        val chains = session?.selections(uri, params.positions.map { offsetOf(uri, it) }) ?: emptyList()
        return CompletableFuture.completedFuture(
            chains.map { chain ->
                // Le plus PROFOND d'abord : chaque maillon englobe le suivant.
                var parent: SelectionRange? = null
                for (link in chain.ranges.asReversed()) {
                    val selection = SelectionRange()
                    selection.range = rangeOf(uri, link.start, link.end)
                    parent?.let { selection.parent = it }
                    parent = selection
                }
                parent ?: SelectionRange().also { it.range = rangeOf(uri, 0, 0) }
            },
        )
    }

    override fun linkedEditingRange(params: org.eclipse.lsp4j.LinkedEditingRangeParams): CompletableFuture<org.eclipse.lsp4j.LinkedEditingRanges> {
        val uri = params.textDocument.uri
        val linked = session?.rangesLiees(uri, offsetOf(uri, params.position))
            ?: return CompletableFuture.completedFuture(null)
        return CompletableFuture.completedFuture(
            org.eclipse.lsp4j.LinkedEditingRanges(
                listOf(
                    rangeOf(uri, linked.opening.start, linked.opening.end),
                    rangeOf(uri, linked.closing.start, linked.closing.end),
                ),
            ),
        )
    }

    // ----------------------------------------------------------------- //
    // Renommage (préparé), actions de code
    // ----------------------------------------------------------------- //

    override fun prepareRename(params: PrepareRenameParams): CompletableFuture<Either3<Range, PrepareRenameResult, PrepareRenameDefaultBehavior>> {
        val uri = params.textDocument.uri
        val renamable = session?.rangeRenamable(uri, offsetOf(uri, params.position))
            ?: return CompletableFuture.completedFuture(null)
        return CompletableFuture.completedFuture(
            Either3.forSecond(
                PrepareRenameResult(rangeOf(uri, renamable.range.start, renamable.range.end), renamable.placeholder),
            ),
        )
    }

    override fun rename(params: RenameParams): CompletableFuture<WorkspaceEdit> {
        val uri = params.textDocument.uri
        val places = session?.rename(uri, offsetOf(uri, params.position)) ?: emptyList()
        val changes = mutableMapOf<String, List<TextEdit>>()
        for (place in places) {
            changes.merge(
                place.uri,
                listOf(editOf(place.uri, place.start, place.end, params.newName)),
                List<TextEdit>::plus,
            )
        }
        val edit = WorkspaceEdit()
        edit.changes = changes
        return CompletableFuture.completedFuture(edit)
    }

    override fun codeAction(params: CodeActionParams): CompletableFuture<List<Either<Command, CodeAction>>> {
        val uri = params.textDocument.uri
        // Les correctifs vivent aux DÉCALAGES des diagnostics : les
        // plages du contexte servent d'ancres (à défaut, la plage requête).
        val anchors = params.context.diagnostics.mapNotNull { it.range?.start }
            .ifEmpty { listOfNotNull(params.range?.start) }
        val actions = mutableListOf<Either<Command, CodeAction>>()
        for (anchor in anchors) {
            val fixes = session?.quickfixes(uri, offsetOf(uri, anchor)) ?: continue
            for (fix in fixes) {
                actions.add(Either.forRight(codeActionOf(uri, fix)))
            }
        }
        return CompletableFuture.completedFuture(actions)
    }

    // ----------------------------------------------------------------- //
    // Couleurs de document
    // ----------------------------------------------------------------- //

    override fun documentColor(params: DocumentColorParams): CompletableFuture<List<ColorInformation>> {
        val uri = params.textDocument.uri
        val colors = session?.couleurs(uri) ?: emptyList()
        return CompletableFuture.completedFuture(
            colors.map { color ->
                ColorInformation(
                    rangeOf(uri, color.start, color.end),
                    Color(color.rouge, color.vert, color.bleu, color.alpha),
                )
            },
        )
    }

    override fun colorPresentation(params: ColorPresentationParams): CompletableFuture<List<ColorPresentation>> {
        val uri = params.textDocument.uri
        val start = offsetOf(uri, params.range.start)
        val end = offsetOf(uri, params.range.end)
        val channels = jo.forge.lsp.engine.xml.api.ChannelsCouleurXml(
            params.color.red,
            params.color.green,
            params.color.blue,
            params.color.alpha,
        )
        val presentations = session?.presentationCouleur(uri, start, end, channels) ?: emptyList()
        return CompletableFuture.completedFuture(
            presentations.map { presentation ->
                ColorPresentation().apply {
                    label = presentation.label
                    textEdit = editOf(uri, presentation.start, presentation.end, presentation.label)
                }
            },
        )
    }

    // ----------------------------------------------------------------- //
    // Service espace (workspace) : non annoncé, silencieux
    // ----------------------------------------------------------------- //

    override fun symbol(
        params: org.eclipse.lsp4j.WorkspaceSymbolParams,
    ): CompletableFuture<Either<List<SymbolInformation>, List<org.eclipse.lsp4j.WorkspaceSymbol>>> {
        // Non annoncé (honnêteté) : réponse vide, jamais d'exception.
        return CompletableFuture.completedFuture(Either.forLeft(emptyList()))
    }

    // ----------------------------------------------------------------- //
    // Conversions : décalages moteur ↔ positions LSP (UTF-16)
    // ----------------------------------------------------------------- //

    /** Le décalage d'une position LSP dans le document ouvert (borné). */
    private fun offsetOf(uri: String, position: Position): Int =
        documents[uri]?.index?.offsetOf(position) ?: 0

    /** La position LSP d'un décalage du document ouvert (bornée). */
    private fun positionOf(uri: String, offset: Int): Position =
        documents[uri]?.index?.positionOf(offset) ?: Position(0, 0)

    /** La plage LSP d'un couple de décalages du document ouvert. */
    private fun rangeOf(uri: String, start: Int, end: Int): Range =
        Range(positionOf(uri, start), positionOf(uri, end))

    /** L'édition LSP d'un couple de décalages et d'un texte de remplacement. */
    private fun editOf(uri: String, start: Int, end: Int, newText: String): TextEdit =
        TextEdit(rangeOf(uri, start, end), newText)

    /**
     * La LOCALISATION LSP d'un emplacement moteur — le fichier CIBLE peut
     * être hors documents ouverts : son index de lignes est lu depuis le
     * disque (cache, invalidé par didChangeWatchedFiles) ; illisible, la
     * plage dégénère honnêtement en (0,0)–(0,0) plutôt qu'un faux offset.
     */
    private fun locationOf(place: LocationXml): Location =
        Location(place.uri, rangeInFile(place.uri, place.start, place.end))

    /** La plage LSP dans un fichier QUELCONQUE (ouvert ou lu au disque). */
    private fun rangeInFile(uri: String, start: Int, end: Int): Range {
        val index = documents[uri]?.index ?: foreignIndexOf(uri) ?: return Range(Position(0, 0), Position(0, 0))
        return Range(index.positionOf(start), index.positionOf(end))
    }

    /** L'index de lignes d'un fichier hors éditeur (cache, lecture disque). */
    private fun foreignIndexOf(uri: String): LineIndex? {
        if (foreignIndexes.containsKey(uri)) return foreignIndexes[uri]
        val index = runCatching {
            val path = java.nio.file.Path.of(java.net.URI.create(uri))
            if (!java.nio.file.Files.isRegularFile(path)) {
                null
            } else {
                LineIndex(java.nio.file.Files.readString(path))
            }
        }.getOrNull() ?: return null
        foreignIndexes[uri] = index
        return index
    }

    /** Le diagnostic LSP d'un diagnostic moteur (même document). */
    private fun diagnosticOf(uri: String, diagnostic: DiagnosticXml): Diagnostic {
        val result = Diagnostic()
        result.code = Either.forLeft<String, Int>(diagnostic.code)
        result.severity = when (diagnostic.severity) {
            SeverityXml.ERROR -> DiagnosticSeverity.Error
            SeverityXml.WARNING -> DiagnosticSeverity.Warning
        }
        result.message = diagnostic.message
        result.range = rangeOf(uri, diagnostic.start, diagnostic.end)
        return result
    }

    /** Le symbole de document LSP (hiérarchique, récursif). */
    private fun symbolOf(uri: String, symbol: SymbolDocumentXml): DocumentSymbol = DocumentSymbol().apply {
        name = symbol.name
        symbol.detail?.let { detail = it }
        kind = symbolKindOf(symbol.kind)
        range = rangeOf(uri, symbol.startRange, symbol.endRange)
        selectionRange = rangeOf(uri, symbol.startSelection, symbol.endSelection)
        children = symbol.children.map { symbolOf(uri, it) }
    }

    /** Le kind LSP d'un genre de symbole moteur (couverture complète de l'énumération). */
    private fun symbolKindOf(kind: KindSymbolXml): SymbolKind = when (kind) {
        KindSymbolXml.ROOT -> SymbolKind.File
        KindSymbolXml.VIEW -> SymbolKind.Class
        KindSymbolXml.CONTAINER -> SymbolKind.Class
        KindSymbolXml.INCLUSION -> SymbolKind.Module
        KindSymbolXml.ENTRY_VALUES -> SymbolKind.Variable
        KindSymbolXml.STYLE -> SymbolKind.Interface
        KindSymbolXml.ITEM -> SymbolKind.Field
        KindSymbolXml.OTHER -> SymbolKind.Field
    }

    /**
     * Le kind LSP d'un genre de complétion moteur (couverture complète) —
     * la facture de la référence : la BALISE y est une CLASSE (l'icône
     * type de la vue), l'ATTRIBUT et la RÉFÉRENCE des CHAMPS, la VALEUR
     * une CONSTANTE d'enum. Le kind LSP `Reference` ne se traduit en
     * AUCUNE icône côté hôte (il y vit inconnu) — le champ le porte.
     */
    private fun completionKindOf(kind: KindCompletionXml): CompletionItemKind = when (kind) {
        KindCompletionXml.BALISE -> CompletionItemKind.Class
        KindCompletionXml.ATTRIBUTE -> CompletionItemKind.Field
        KindCompletionXml.VALUE_ENUM -> CompletionItemKind.EnumMember
        KindCompletionXml.VALUE_FANION -> CompletionItemKind.EnumMember
        KindCompletionXml.REFERENCE -> CompletionItemKind.Field
        KindCompletionXml.ENTRY_VALUES -> CompletionItemKind.Class
        KindCompletionXml.STYLE -> CompletionItemKind.Field
    }

    /**
     * L'action de code LSP d'un correctif moteur (éditions DANS le
     * fichier courant). Le COLIS data (chantier G — l'entrée `values`
     * du correctif « extraire vers @string ») voyage dans
     * `CodeAction.data` : l'HÔTE crée l'artefact (miroir du colis de
     * dépendance Kotlin, lot L16 — le moteur ne fait AUCUNE E/S).
     */
    private fun codeActionOf(uri: String, fix: QuickfixXml): CodeAction {
        val edit = WorkspaceEdit()
        edit.changes = mapOf(uri to fix.edits.map { editOf(uri, it.start, it.end, it.text) })
        return CodeAction().apply {
            title = fix.title
            kind = CodeActionKind.QuickFix
            this.edit = edit
            if (fix.data.isNotEmpty()) {
                val data = com.google.gson.JsonObject()
                fix.data.forEach { (cle, valeur) -> data.addProperty(cle, valeur) }
                setData(data)
            }
        }
    }

    /**
     * Chantier H du plan de parité XML — la coloration SÉMANTIQUE
     * (`textDocument/semanticTokens/full`) : la réponse est le VECTEUR
     * ENCODÉ EN DELTAS RELATIFS (5 entiers par jeton : deltaLigne,
     * deltaColonne, longueur, type, modificateurs — miroir du vecteur
     * Kotlin V-I2). Document absent : data VIDE (jamais null, jamais
     * d'exception).
     */
    override fun semanticTokensFull(params: org.eclipse.lsp4j.SemanticTokensParams): CompletableFuture<org.eclipse.lsp4j.SemanticTokens> {
        val uri = params.textDocument.uri
        val tokens = session?.tokensSemantic(uri).orEmpty()
        val legendTypes = listOf("namespace", "resource")
        val data = ArrayList<Int>(tokens.size * 5)
        var previousLine = 0
        var previousColumn = 0
        for (token in tokens) {
            val position = positionOf(uri, token.offset)
            val line = position.line
            val column = position.character
            data.add(line - previousLine)
            data.add(if (line == previousLine) column - previousColumn else column)
            data.add(token.length)
            data.add(legendTypes.indexOf(nameTypeLsp(token.kind)).let { if (it < 0) 0 else it })
            // Le bitfield : `declaration` est le bit 0.
            data.add(if (token.declaration) 1 else 0)
            previousLine = line
            previousColumn = column
        }
        return CompletableFuture.completedFuture(org.eclipse.lsp4j.SemanticTokens(data))
    }

    /** Le nom LSP d'un genre de jeton (l'index de la légende). */
    private fun nameTypeLsp(kind: jo.forge.lsp.engine.xml.api.KindTokenSemanticXml): String =
        when (kind) {
            jo.forge.lsp.engine.xml.api.KindTokenSemanticXml.NAMESPACE -> "namespace"
            jo.forge.lsp.engine.xml.api.KindTokenSemanticXml.RESOURCE -> "resource"
        }

    /**
     * Chantier E — les INDICES INLAY (`textDocument/inlayHint`) :
     * l'aperçu de la valeur RÉSOLUE d'une référence, ancré après le
     * guillemet fermant. Document absent : liste VIDE.
     */
    override fun inlayHint(params: org.eclipse.lsp4j.InlayHintParams): CompletableFuture<List<org.eclipse.lsp4j.InlayHint>> {
        val uri = params.textDocument.uri
        val indices = session?.indicesInlay(uri).orEmpty()
        return CompletableFuture.completedFuture(
            indices.map { indice ->
                org.eclipse.lsp4j.InlayHint(
                    positionOf(uri, indice.offset),
                    Either.forLeft(indice.label),
                )
            },
        )
    }

    /**
     * Chantier E — l'AIDE DE SIGNATURE de valeur
     * (`textDocument/signatureHelp`) : le format de l'attribut et son
     * ensemble fermé — la même preuve que la règle B2.
     */
    override fun signatureHelp(params: org.eclipse.lsp4j.SignatureHelpParams): CompletableFuture<org.eclipse.lsp4j.SignatureHelp> {
        val uri = params.textDocument.uri
        val offset = offsetOf(uri, params.position)
        val aide = session?.aideSignature(uri, offset)
        val reponse = org.eclipse.lsp4j.SignatureHelp()
        if (aide == null) {
            reponse.signatures = emptyList()
            return CompletableFuture.completedFuture(reponse)
        }
        val signature =
            org.eclipse.lsp4j.SignatureInformation().apply {
                label = aide.label
                parameters =
                    aide.valeurs.map { valeur ->
                        org.eclipse.lsp4j.ParameterInformation(valeur)
                    }
            }
        reponse.signatures = listOf(signature)
        reponse.activeSignature = 0
        reponse.activeParameter = aide.valeurActive
        return CompletableFuture.completedFuture(reponse)
    }

    // ----------------------------------------------------------------- //
    // Diagnostics : publication débouncée
    // ----------------------------------------------------------------- //

    /** Programme la publication des diagnostics de l'URI (remplace la pendante). */
    private fun scheduleDiagnostics(uri: String) {
        pendingPublications.remove(uri)?.cancel(false)
        pendingPublications[uri] = scheduler.schedule(
            { publishDiagnostics(uri) },
            DIAGNOSTICS_DEBOUNCE_MS,
            TimeUnit.MILLISECONDS,
        )
    }

    /** Publie les diagnostics courants de l'URI (et retire la pendante). */
    private fun publishDiagnostics(uri: String) {
        pendingPublications.remove(uri)
        val diagnostics = session?.diagnostics(uri) ?: return
        val version = documents[uri]?.version
        val params = PublishDiagnosticsParams(uri, diagnostics.map { diagnosticOf(uri, it) })
        if (version != null) params.version = version.toInt()
        client?.publishDiagnostics(params)
    }

    // ----------------------------------------------------------------- //
    // Types internes : documents, index de lignes
    // ----------------------------------------------------------------- //

    /** Le miroir d'un document ouvert : texte + version + index de lignes. */
    private class OpenDocument(val text: String, val version: Long) {
        val index: LineIndex = LineIndex(text)
    }

    /**
     * L'index de lignes d'un texte : conversion décalages ↔ positions LSP.
     * Le compte de Kotlin String EST en unités UTF-16 (contrat LSP des
     * positions) — aucune conversion d'encodage à faire.
     */
    private class LineIndex(text: String) {
        /** Le décalage de DÉBUT de chaque ligne (la ligne 0 commence à 0). */
        private val lineStarts: IntArray = run {
            val starts = mutableListOf(0)
            var offset = 0
            for (character in text) {
                if (character == '\n') starts.add(offset + 1)
                offset++
            }
            starts.toIntArray()
        }

        /** Le texte total (borne supérieure des décalages). */
        private val length: Int = text.length

        /** Le décalage d'une position (borné à la ligne/colonne existantes). */
        fun offsetOf(position: Position): Int {
            val line = position.line.coerceIn(0, lineStarts.size - 1)
            val nextStart = if (line + 1 < lineStarts.size) lineStarts[line + 1] - 1 else length
            val maxColumn = (nextStart - lineStarts[line]).coerceAtLeast(0)
            val column = position.character.coerceIn(0, maxColumn)
            return (lineStarts[line] + column).coerceAtMost(length)
        }

        /** La position d'un décalage (recherche dichotomique de la ligne). */
        fun positionOf(offset: Int): Position {
            val bounded = offset.coerceIn(0, length)
            var low = 0
            var high = lineStarts.size - 1
            while (low < high) {
                val middle = (low + high + 1) / 2
                if (lineStarts[middle] <= bounded) low = middle else high = middle - 1
            }
            return Position(low, bounded - lineStarts[low])
        }
    }

    public companion object {
        /**
         * Les capacités du moteur XML — EXACTEMENT ce qui est servi par la
         * session (honnêteté : aucune capability fantôme). Sert la
         * contribution [EngineXml.contributeCapabilities] (le serveur
         * lsp-core reste maître de textDocumentSync et du bloc workspace —
         * ADR 0007 ; l'annonce d'origine `Full` devient `Incremental`,
         * l'adaptateur applique les plages).
         */
        public fun capabilitiesOfEngine(): ServerCapabilities = ServerCapabilities().apply {
            positionEncoding = "utf-16"
            completionProvider = org.eclipse.lsp4j.CompletionOptions(false, listOf("<", "/", ":", "=", "@", "."))
            hoverProvider = Either.forLeft(true)
            definitionProvider = Either.forLeft(true)
            referencesProvider = Either.forLeft(true)
            documentHighlightProvider = Either.forLeft(true)
            documentSymbolProvider = Either.forLeft(true)
            foldingRangeProvider = Either.forLeft(true)
            documentFormattingProvider = Either.forLeft(true)
            documentRangeFormattingProvider = Either.forLeft(true)
            renameProvider = Either.forRight(RenameOptions().apply { prepareProvider = true })
            codeActionProvider = Either.forRight(
                org.eclipse.lsp4j.CodeActionOptions().apply { codeActionKinds = listOf(CodeActionKind.QuickFix) },
            )
            colorProvider = Either.forLeft(true)
            selectionRangeProvider = Either.forLeft(true)
            linkedEditingRangeProvider = Either.forLeft(true)
            // Chantier E du plan de parité XML — les INDICES INLAY (aperçu
            // de la valeur résolue) et l'AIDE DE SIGNATURE de valeur
            // (format + ensemble fermé).
            inlayHintProvider = Either.forLeft(true)
            signatureHelpProvider =
                org.eclipse.lsp4j.SignatureHelpOptions(listOf("=", "\""))
            // Chantier H du plan de parité XML — la coloration
            // SÉMANTIQUE : la légende (namespace, resource ; le
            // modificateur `declaration`) et le mode PLEIN document.
            semanticTokensProvider =
                org.eclipse.lsp4j.SemanticTokensWithRegistrationOptions(
                    org.eclipse.lsp4j.SemanticTokensLegend(
                        listOf("namespace", "resource"),
                        listOf("declaration"),
                    ),
                ).apply {
                    full = Either.forLeft(true)
                }
        }
    }
}
