# Écrire un fournisseur de modèle

> Le contrat SPI : `provider-api` (module `jo.forge.lsp.provider`). Les
> fournisseurs trouvent, chargent et surveillent le modèle d'espace de
> travail ; les serveurs l'assemblent. ADR 0005 : le serveur consomme une
> source NEUTRE (`lsp-core/model/ModelSource`), l'adaptation vit dans les
> modules `server-*` (L8).

## L'interface `ModelProvider`

```kotlin
public interface ModelProvider {
    public val id: String          // « file », « static », « gradle »…
    public val priority: Int       // la plus HAUTE gagne la découverte
    public fun discover(root: Path): DiscoveredModel?
    public fun load(discovered: DiscoveredModel): ProviderResult
    public fun watch(discovered: DiscoveredModel, onChange: () -> Unit): AutoCloseable
    public fun buildFiles(root: Path): List<Path> = emptyList()
}
```

- **Découverte** : ne JAMAIS lancer quoi que ce soit — juste regarder si
  votre format existe sous la racine. Priorités en place : `file` (100,
  `.forge/workspace.json`), `static` (50, `.forge-lsp.json`), les
  conventions n'ont pas de fichier (elles servent quand rien n'est trouvé).
- **Chargement** : la validation passe TOUJOURS par `workspace-model`
  (`ModelIo.read` / `ModelReader.read`) — un fournisseur n'invente pas ses
  règles. Le résultat porte l'origine lisible et le drapeau `degraded`
  (annonce de mode limité).
- **Surveillance** : `FileWatching.watch(fichier)` fait le travail
  (WatchService, fil démon, amortissement 100 ms d'une rafale) ; le rappel
  peut venir de n'importe quel fil.
- **Fraîcheur** : listez vos fichiers de build dans `buildFiles` et
  calculez l'empreinte avec `BuildFilesHash.sha256` — l'ALGORITHME est un
  contrat (le script Gradle L7 et Forge I-B l'implémentent aussi) :
  pour chaque fichier trié par chemin relatif, une ligne `<chemin>` puis
  une ligne `sha256:<hex du contenu>` ; l'empreinte globale est le
  sha256 de la concaténation, préfixée `sha256:`.

## Les fournisseurs livrés (L2)

| Module | Fichier | Rôle |
|---|---|---|
| `provider-file` | `.forge/workspace.json` | Le modèle écrit par Forge (I-B) ou par le script Gradle (L7) — validation complète, surveillance, fraîcheur |
| `provider-static` | `.forge-lsp.json` | Le modèle écrit à la main : mêmes schéma et bibliothèque, assouplissements signalés (`schemaVersion` défaut 1.0.0, `kind` défaut java-library) ; repli conventions si le fichier est invalide |
| (L7) `provider-gradle` | script d'initialisation | Écrit `.forge/workspace.json` depuis un vrai build Gradle |
| — | conventions | `Conventions.detect` : sans modèle, racines standard, mode limité ANNONCÉ |

## L'adaptation vers le serveur (L8)

`lsp-core` ne voit PAS les fournisseurs (règles ADR 0001) : il consomme
`ModelSource` (chargement initial, fraîcheur, surveillance). L'assembleur
d'un serveur construit l'adaptateur :

```kotlin
val source = object : ModelSource {
    override val description = decouverte.description
    override fun initialLoad() =
        adapt(provider.load(decouverte))          // LoadedModel du core
    override fun freshness(snapshot) = …          // via BuildFilesHash
    override fun startWatching(onChange) =
        verrou = provider.watch(decouverte) { onChange() }
    override fun stop() = verrou.close()
}
LspServerFactory.build(source, options)
```

Un fournisseur embarqué (application Android, client CodeIDE) peut
implémenter `ModelSource` directement sans passer par un fichier.
