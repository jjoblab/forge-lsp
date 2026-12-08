package jo.forge.lsp.engine.java.index

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.zip.ZipFile
import jo.forge.lsp.core.index.SymbolIndex
import jo.forge.lsp.engine.java.IndexNames
import org.eclipse.jdt.internal.compiler.classfmt.ClassFileConstants
import org.eclipse.jdt.internal.compiler.classfmt.ClassFileReader

/**
 * L'INDEX PERSISTANT des dépendances (lot L4, §7.2 du prompt) : les FQCN des
 * jars du classpath, sur disque — « ouverture rapide, pas de re-scan complet
 * à chaque démarrage ; invalidation par empreinte de jar ».
 *
 * Il implémente les DEUX contrats :
 *  - [IndexNames] : le port SPI du moteur (fiche 034 du cahier de code-lsp —
 *    l'implémentation de production que le pont `:index` (CIDX, retiré du
 *    socle) branchait ; elle renaît ICI, dans le dépôt forge-lsp) ;
 *  - [SymbolIndex] : l'API partagée de lsp-core (les autres moteurs et le
 *    serveur interrogent les symboles Java par cette voie — ADR 0001).
 *
 * ## Format versionné (v1)
 *
 * Un fichier `index-java-v1.tsv` dans le répertoire de cache : une ligne
 * `J <chemin> <empreinte> <nb>` par jar, suivie de ses FQCN (un par ligne).
 * L'EMPREINTE d'un jar = `taille:millis` — rapide (pas de hash du contenu),
 * déterministe, suffisante pour des artefacts immuables de cache (un jar de
 * dépendance ne change JAMAIS de contenu à empreinte égale). Au démarrage :
 * les jars dont l'empreinte correspond sont repris DU CACHE sans ouverture ;
 * les autres sont scannés (entrées `.class` → FQCN) ; le fichier est réécrit
 * ATOMIQUEMENT (temporaire + renommage) seulement s'il a changé.
 *
 * ## Membres statiques
 *
 * `membersStatic` lit le `.class` porteur À LA DEMANDE (jamais au scan :
 * un jar non consulté ne paie rien) par le lecteur de fichiers de classe
 * d'ECJ — même binaire que le moteur (`ecj-art`, D2).
 *
 * ## Dégradation honnête
 *
 * [SymbolIndex.inDocument] : les SOURCES du projet ne sont PAS indexées ici
 * (le moteur les lit en direct — l'index couvre les DÉPENDANCES) : la
 * réponse est [SymbolIndex.QueryResult.Unavailable], jamais un faux vide.
 */
public class IndexJarPersistant public constructor(
    /** Le répertoire de cache (créé s'il n'existe pas). */
    public val repertoireCache: Path,
    jars: List<Path>,
) : IndexNames, SymbolIndex {

    /** L'en-tête du format — tout écart de version invalide le cache. */
    private val entete = "forge-lsp-index-java\tv1"

    /** Le fichier de cache. */
    private val fichierCache: Path = repertoireCache.resolve("index-java-v1.tsv")

    /** Jar → ses FQCN (l'annuaire principal, immuable après construction). */
    private val fqcnsParJar: Map<String, List<String>>

    /** FQCN → jar porteur. */
    private val jarParFqcn: MutableMap<String, String> = mutableMapOf()

    /** Nom simple → FQCN porteurs (BRUTS, `$` compris — le moteur filtre). */
    private val fqcnsParNom: MutableMap<String, MutableList<String>> = mutableMapOf()

    /** Paquet → noms simples de types (annuaire de paquets). */
    private val nomsParPaquet: MutableMap<String, MutableSet<String>> = mutableMapOf()

    /** Les noms simples connus, TRIÉS (recherche par préfixe dichotomique). */
    private val nomsTries: List<String>

    /** Les FQCN connus, TRIÉS (recherche par préfixe qualifié). */
    private val fqcnsTries: List<String>

    /**
     * Le nombre de jars RE-SCANNÉS à la construction (les autres viennent
     * du cache) — la sonde d'observabilité : 0 au démarrage à chaud, le
     * test d'acceptation L4 l'asserte.
     */
    public val jarsRescannes: Int

    init {
        Files.createDirectories(repertoireCache)
        val cache = lireCache()
        val resultat = mutableMapOf<String, List<String>>()
        var rescans = 0
        for (jar in jars.distinct().sorted()) {
            val chemin = jar.toAbsolutePath().normalize().toString()
            val empreinte = empreinteDe(jar)
            val duCache = cache[chemin]?.takeIf { it.first == empreinte }?.second
            if (duCache != null) {
                resultat[chemin] = duCache
            } else {
                resultat[chemin] = scannerJar(jar)
                rescans++
            }
        }
        // Le cache ne retient QUE les jars vivants (un jar disparu du
        // modèle quitte l'index — invalidation par retrait).
        if (resultat != cache.mapValues { (_, v) -> v.second }) {
            ecrireCache(resultat)
        }
        fqcnsParJar = resultat
        for ((jar, fqcns) in resultat) {
            for (fqcn in fqcns) {
                jarParFqcn[fqcn] = jar
                val nom = nomSimpleDe(fqcn)
                fqcnsParNom.getOrPut(nom) { mutableListOf() }.add(fqcn)
                val paquet = fqcn.substringBeforeLast('.', "")
                if (paquet.isNotEmpty()) {
                    nomsParPaquet.getOrPut(paquet) { mutableSetOf() }.add(fqcn.substringAfterLast('.'))
                }
            }
        }
        // Les paquets INTERMÉDIAIRES existent aussi (java.util.Map → java.util).
        for (paquet in nomsParPaquet.keys.toList()) {
            var parent = paquet.substringBeforeLast('.', "")
            while (parent.isNotEmpty()) {
                nomsParPaquet.getOrPut(parent) { mutableSetOf() }
                parent = parent.substringBeforeLast('.', "")
            }
        }
        nomsTries = fqcnsParNom.keys.sorted()
        fqcnsTries = jarParFqcn.keys.sorted()
        jarsRescannes = rescans
    }

    // ------------------------------------------------------------------ //
    // Le port IndexNames (le moteur — fiche 034)
    // ------------------------------------------------------------------ //

    /** L'index est construit SYNCHRONEMENT : toujours prêt. */
    override fun isPret(): Boolean = true

    /** Un index prêt exécute l'observateur immédiatement (contrat du cahier). */
    override fun addObserverPret(observer: () -> Unit) {
        observer()
    }

    override fun jarOf(fqcn: String): String? = jarParFqcn[fqcn]

    override fun namesPerPrefix(prefix: String, limit: Int): List<String> {
        if (prefix.isEmpty()) return emptyList()
        val debut = borneInferieure(nomsTries, prefix)
        val resultat = mutableListOf<String>()
        var i = debut
        while (i < nomsTries.size && nomsTries[i].startsWith(prefix) && resultat.size < limit) {
            resultat.add(nomsTries[i])
            i++
        }
        return resultat
    }

    override fun fqnsForSimpleName(name: String): List<String> =
        fqcnsParNom[name]?.toList() ?: emptyList()

    override fun isPkg(pkg: String): Boolean = nomsParPaquet.containsKey(pkg)

    override fun subPkgsDirects(pkg: String): List<String> {
        val prefixe = if (pkg.isEmpty()) "" else "$pkg."
        return nomsParPaquet.keys
            .filter { it != pkg && it.startsWith(prefixe) && !it.removePrefix(prefixe).contains('.') }
            .map { it.removePrefix(prefixe) }
            .sorted()
    }

    override fun typesInPkg(pkg: String): List<String> =
        nomsParPaquet[pkg]?.map { if (pkg.isEmpty()) it else "$pkg.$it" }?.sorted() ?: emptyList()

    override fun membersStatic(fqcn: String): List<String> {
        val jar = jarParFqcn[fqcn] ?: return emptyList()
        return try {
            ZipFile(jar).use { zip ->
                val lecteur = ClassFileReader.read(zip, fqcn.replace('.', '/') + ".class", true)
                    ?: return emptyList()
                val noms = linkedSetOf<String>()
                for (champ in lecteur.fields) {
                    if (champ.modifiers and ClassFileConstants.AccStatic != 0) {
                        noms.add(String(champ.name))
                    }
                }
                for (methode in lecteur.methods) {
                    if (methode.modifiers and ClassFileConstants.AccStatic != 0) {
                        // ECJ nomme le sélecteur de méthode « getSelector ».
                        noms.add(String(methode.selector))
                    }
                }
                noms.filter { it != "<clinit>" }
            }
        } catch (_: IOException) {
            emptyList()
        } catch (_: org.eclipse.jdt.internal.compiler.classfmt.ClassFormatException) {
            emptyList()
        }
    }

    // ------------------------------------------------------------------ //
    // L'API partagée SymbolIndex (lsp-core — les autres moteurs, le serveur)
    // ------------------------------------------------------------------ //

    override fun byName(name: String, exact: Boolean): SymbolIndex.QueryResult {
        val symboles = (if (exact) fqnsForSimpleName(name) else namesPerPrefix(name, 200).flatMap { fqnsForSimpleName(it) })
            .map { fqcn -> symboleDe(fqcn) }
        return SymbolIndex.QueryResult.Found(symboles)
    }

    override fun byQualifiedPrefix(prefix: String): SymbolIndex.QueryResult {
        val debut = borneInferieure(fqcnsTries, prefix)
        val resultat = mutableListOf<SymbolIndex.Symbol>()
        var i = debut
        while (i < fqcnsTries.size && fqcnsTries[i].startsWith(prefix) && resultat.size < 200) {
            resultat.add(symboleDe(fqcnsTries[i]))
            i++
        }
        return SymbolIndex.QueryResult.Found(resultat)
    }

    /** Les SOURCES ne sont pas couvertes par cet index (dépendances seules). */
    override fun inDocument(uri: String): SymbolIndex.QueryResult =
        SymbolIndex.QueryResult.Unavailable(
            "l'index persistant couvre les dépendances (jars), pas les sources du projet"
        )

    /** Invalide un jar : retrait honnête des structures vivantes. */
    override fun invalidateJar(jar: Path) {
        // Le re-scan réel se fait à la prochaine construction (le modèle
        // remplace l'index avec les jars vivants) ; ici : retrait honnête.
        val chemin = jar.toAbsolutePath().normalize().toString()
        fqcnsParJar[chemin]?.forEach { fqcn ->
            jarParFqcn.remove(fqcn)
            fqcnsParNom[nomSimpleDe(fqcn)]?.remove(fqcn)
        }
    }

    /** Rien à libérer à long terme (structures mémoire) — le cache est déjà écrit. */
    override fun close(): Unit = Unit

    // ------------------------------------------------------------------ //
    // Persistance
    // ------------------------------------------------------------------ //

    /** L'empreinte d'un jar : taille + dernier instant de modification. */
    private fun empreinteDe(jar: Path): String {
        val attributs = try {
            Files.readAttributes(jar, java.nio.file.attribute.BasicFileAttributes::class.java)
        } catch (_: IOException) {
            return "absent"
        }
        return "${attributs.size()}:${attributs.lastModifiedTime().toMillis()}"
    }

    /** Les entrées `.class` d'un jar, en FQCN (BRUTS, `$` compris). */
    private fun scannerJar(jar: Path): List<String> = try {
        ZipFile(jar.toFile()).use { zip ->
            zip.entries().asSequence()
                .filter { !it.isDirectory && it.name.endsWith(".class") && !it.name.startsWith("META-INF/") }
                .map { it.name.removeSuffix(".class").replace('/', '.') }
                .toList()
        }
    } catch (_: IOException) {
        emptyList()
    }

    /** Lit le cache : chemin → (empreinte, FQCN). Vide si absent/corrompu. */
    private fun lireCache(): Map<String, Pair<String, List<String>>> {
        if (!Files.isRegularFile(fichierCache)) return emptyMap()
        return try {
            val lignes = Files.readAllLines(fichierCache)
            if (lignes.firstOrNull() != entete) return emptyMap()
            val resultat = mutableMapOf<String, Pair<String, List<String>>>()
            var i = 1
            while (i < lignes.size) {
                val morceaux = lignes[i].split('\t')
                if (morceaux.size != 4 || morceaux[0] != "J") return emptyMap()
                val chemin = morceaux[1]
                val empreinte = morceaux[2]
                val nombre = morceaux[3].toIntOrNull() ?: return emptyMap()
                val fqcns = (i + 1 until i + 1 + nombre).mapNotNull { j -> lignes.getOrNull(j) }
                if (fqcns.size != nombre || fqcns.any { it.startsWith("J\t") }) return emptyMap()
                resultat[chemin] = empreinte to fqcns
                i += 1 + nombre
            }
            resultat
        } catch (_: IOException) {
            emptyMap()
        }
    }

    /** Écrit le cache ATOMIQUEMENT (temporaire puis renommage). */
    private fun ecrireCache(contenu: Map<String, List<String>>) {
        try {
            val lignes = mutableListOf(entete)
            for ((chemin, fqcns) in contenu.entries.sortedBy { it.key }) {
                lignes.add("J\t$chemin\t${empreinteDe(Path.of(chemin))}\t${fqcns.size}")
                lignes.addAll(fqcns)
            }
            val temporaire = fichierCache.resolveSibling(fichierCache.fileName.toString() + ".tmp")
            Files.write(temporaire, lignes)
            try {
                Files.move(temporaire, fichierCache, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temporaire, fichierCache, StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (_: IOException) {
            // Le cache est une OPTIMISATION : un échec d'écriture ne casse
            // jamais le serveur (le prochain démarrage re-scannera).
        }
    }

    // ------------------------------------------------------------------ //
    // Outils
    // ------------------------------------------------------------------ //

    /** Le symbole lsp-core d'un FQCN. */
    private fun symboleDe(fqcn: String): SymbolIndex.Symbol =
        SymbolIndex.Symbol(
            name = nomSimpleDe(fqcn),
            qualifiedName = fqcn,
            kind = "class",
            container = fqcn.substringBeforeLast('.', "").ifEmpty { null },
            locationUri = jarParFqcn[fqcn]?.let { "jar:file://$it" },
        )

    /** Le nom simple d'un FQCN (après le dernier `.` ET le dernier `$`). */
    private fun nomSimpleDe(fqcn: String): String =
        fqcn.substringAfterLast('.').substringAfterLast('$')

    /** La borne inférieure dichotomique d'un préfixe dans une liste triée. */
    private fun borneInferieure(tri: List<String>, prefixe: String): Int {
        var bas = 0
        var haut = tri.size
        while (bas < haut) {
            val milieu = (bas + haut) / 2
            if (tri[milieu] < prefixe) bas = milieu + 1 else haut = milieu
        }
        return bas
    }
}
