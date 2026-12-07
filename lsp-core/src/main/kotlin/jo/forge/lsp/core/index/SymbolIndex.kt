package jo.forge.lsp.core.index

import java.nio.file.Path

/**
 * L'API d'index partagé (§8) : symboles et références, commune aux moteurs —
 * ils ne se connaissent pas entre eux (ADR 0001) mais se parlent PAR cette
 * interface (ex. « de Kotlin vers un symbole Java »).
 *
 * Lot L2 : le CONTRAT seulement. La persistance sur disque (format
 * versionné, invalidation par empreinte de jar, ouverture en lecture
 * seule) est livrée avec le premier moteur qui l'implémente (L4) —
 * consigné dans docs/limites.md.
 */
public interface SymbolIndex : AutoCloseable {

    /** Un symbole indexé. */
    public data class Symbol(
        /** Nom simple (« findViewById »). */
        public val name: String,
        /** Le symbole qualifié (« android.app.Activity.findViewById »). */
        public val qualifiedName: String,
        /** Le kind LSP (class, method, field, interface…). */
        public val kind: String,
        /** Le conteneur qualifié, ou null au niveau supérieur. */
        public val container: String?,
        /** L'URI du fichier de définition (jar: ou file:). */
        public val locationUri: String?,
    )

    /** Un résultat de recherche avec sa cause (quand l'information manque). */
    public sealed interface QueryResult {
        /** Symboles trouvés (possiblement vides). */
        public data class Found(public val symbols: List<Symbol>) : QueryResult

        /** L'index ne sait pas répondre (pas encore construit, hors périmètre) —
         *  dégradation honnête : le répondeur doit le DIRE, jamais inventer. */
        public data class Unavailable(public val reason: String) : QueryResult
    }

    /** Recherche par nom simple (préfixe ou exact selon [exact]). */
    public fun byName(name: String, exact: Boolean = false): QueryResult

    /** Recherche par préfixe qualifié (« android.app.Act »). */
    public fun byQualifiedPrefix(prefix: String): QueryResult

    /** Symboles définis dans un fichier (URI file: ouvert ou sur disque). */
    public fun inDocument(uri: String): QueryResult

    /** Invalide tout ce qui touche une empreinte de jar changée. */
    public fun invalidateJar(jar: Path)
}

/**
 * L'index CROISÉ entre langages (§4.2) : le pont Kotlin↔Java (et demain
 * XML→classes). Les moteurs s'enregistrent comme PROVIDEURS pour leur
 * langage ; les requêtes tombent sur les autres.
 */
public interface CrossLanguageSymbolIndex {

    /** Recherche un symbole Java depuis un autre langage (ex. Kotlin). */
    public fun javaSymbol(simpleName: String): SymbolIndex.QueryResult

    /** Recherche un symbole Kotlin depuis un autre langage (ex. Java). */
    public fun kotlinSymbol(simpleName: String): SymbolIndex.QueryResult
}
