package jo.forge.lsp.core

import com.google.gson.Gson
import java.nio.file.Path

/**
 * Le modèle initial annoncé PAR LE CLIENT — `initializationOptions.workspaceModel`
 * (ADR 0012). Deux formes, la même voix :
 *
 *  - **un chemin** (chaîne) : le fichier de modèle que le client désigne —
 *    il peut vivre HORS de l'espace de travail (un miroir de projet SAF,
 *    un fichier téléchargé) ;
 *  - **un contenu** (objet JSON, ou une chaîne qui commence par `{`) : le
 *    modèle lui-même, passé en ligne — la voie des hôtes sans système de
 *    fichiers réel (l'IDE Android).
 *
 * Tolérant : sans `workspaceModel`, ou d'une forme inconnue, l'annonce est
 * absente — la source garde sa chaîne de découverte (fichier > statique >
 * conventions). Un chemin qui n'existe pas N'est PAS une erreur ici : la
 * source chargera ce qu'elle pourra et le DIRA (dégradation honnête).
 */
public object ModeleInitialClient {

    /** La clé attendue dans initializationOptions. */
    public const val CLE: String = "workspaceModel"

    private val gson = Gson()

    /** Le chemin annoncé, ou le contenu — l'un ou l'autre, jamais les deux. */
    public data class Annonce(public val chemin: Path?, public val contenu: String?)

    /**
     * Analyse les initializationOptions bruts de lsp4j (l'arbre gson :
     * map, liste, chaîne…). Null : pas d'annonce.
     */
    public fun parse(options: Any?): Annonce? {
        if (options !is Map<*, *>) return null
        return when (val valeur = options[CLE]) {
            null -> null
            // Une chaîne : un chemin de fichier… SAUF si elle ouvre une
            // accolade — c'est alors le modèle lui-même, en ligne.
            is String -> if (valeur.trimStart().startsWith("{")) {
                Annonce(chemin = null, contenu = valeur)
            } else {
                Annonce(chemin = Path.of(valeur), contenu = null)
            }
            // Un objet : le modèle lui-même — resérialisé tel que reçu.
            is Map<*, *> -> Annonce(chemin = null, contenu = gson.toJson(valeur))
            else -> null
        }
    }
}
