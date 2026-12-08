# ADR 0008 — Le portage du moteur XML (lot L5) : fidélité JUnit 4, sync incrémentale assumée, nourrissage par le modèle

## Contexte

Le lot L5 porte `engine-xml` ← `lsp-xml/moteur` de code-lsp (module `:xml`,
51 fichiers principaux, 30 de test, 283 tests verts déclarés). Le moteur est
pur Kotlin SANS dépendance (parseur tolérant écrit main — comportement
identique JVM/ART, aucune bibliothèque XML sur le chemin critique). Trois
décisions de portage ne tombent pas sous le sens de l'ADR 0007 (écrite pour
le moteur Java) et sont consignées ici.

## Options et décisions

### 1. La suite JUnit 4 porte sur l'engine vintage — pas de conversion

La suite `:xml` de code-lsp est JUnit 4 (`org.junit.Test`, 13 fichiers à
`@Rule TemporaryFolder`, `Assume.assumeTrue`, assertions à message PREMIER
argument). Le dépôt forge-lsp fait tourner la plateforme JUnit 5
(`useJUnitPlatform()`).

- **Convertir vers Jupiter** : risque de dérive SILENCIEUSE (l'ordre des
  arguments des assertions change entre JUnit 4 et 5 — un `assertEquals(
  message, attendu, réel)` converti à la va-vite compare la mauvaise paire
  sans jamais échouer).
- **Garder JUnit 4 sur l'engine vintage** (`junit-vintage-engine` dans la
  plateforme JUnit 5) : les tests tournent À L'IDENTIQUE, zéro modification.

**Décision : l'engine vintage.** La règle « reprendre les tests, ne jamais
les affaiblir » prime sur l'uniformité des frameworks ; le choix de code-lsp
(JUnit 4 pour `:xml`, JUnit 5 pour `:java`/`:kotlin`) est conservé tel quel
et documenté dans `engine-xml/build.gradle.kts`.

### 2. `textDocumentSync` : l'annonce passe `Full` → `Incremental` — l'adaptateur applique les plages

`lspxml` d'origine annonçait `Full` (plein texte) et lisait le DERNIER
changement comme texte intégral. En forge-lsp, le serveur lsp-core est
maître de `textDocumentSync` (ADR 0007) et annonce `Incremental` : un client
conforme peut envoyer des changements à PLAGE — que l'original ignorait
(il aurait pris le fragment pour le document entier).

**Décision : l'adaptateur applique les plages.** `ServiceDocumentsXml.didChange`
distingue : changement sans plage = texte intégral (contrat historique),
changement AVEC plage = application incrémentale au miroir (unités UTF-16).
Le comportement plein texte est inchangé, les clients Incremental sont
servis correctement — un écart STRICTEMENT plus honnête que l'original.

### 3. Le nourrissage : le modèle remplace le pont `:forge-bridge`

Dans code-lsp, le pont `:forge-bridge` poussait un `ClasspathXml` construit
depuis le protocole v8 de Forge (avec des ARCHIVES `.aar` pour les
ressources de bibliothèques). En forge-lsp, `EngineXml.onSnapshot` traduit
le `workspace-model` :

- `directoryPlateforme` : le parent du `platformJar` du premier module
  Android (`platforms/android-XX`, les données du catalogue) ;
- `rootsSources` : `resourceRoots` des source sets (+ racines Java/Kotlin
  dont le parent/res couvre la convention AGP) + `resourceDirs`/
  `generatedResourceDirs` du fait Android ;
- `filesRTxt` : les `rTxt` des AAR EXPLOSÉS — **le modèle forge-lsp ne porte
  pas d'archives `.aar`** : les NOMS des ressources de bibliothèques viennent
  des R.txt (la moitié valeur du `.aar`), les dossiers `res/` explosés ne
  sont PAS indexés comme bibliothèques (l'entrée `definirAar` du moteur
  attend des zips) — limite consignée dans `docs/limites.md` ;
- `viewNames` : `VueNomsJars` (code neuf) — les FQCN des jars de
  compilation (jars + classes d'AAR), reconstruits sur empreinte, pour la
  garde « balise inconnue » X4.

**L'ordre forge-lsp n'est pas l'ordre du pont** : le modèle peut remplacer
l'état APRÈS des `didOpen` (le chargement de fond suit `initialized`). Le
moteur nourrit en fil de fond (ADR 0211 de code-lsp) ; `EngineXml` observe
les événements du passeur et REPUBLIE les documents ouverts quand un
passage aboutit (`PRET`/`PARTIAL`) — le miroir du LIVE-REPUBLISH de
l'adaptateur Java (L4), par l'observateur d'indexation au lieu des
auditeurs d'environnement.

## Conséquences

- `CapabilitiesMerger` (lsp-core) gagne `colorProvider` : le moteur XML est
  le premier à contribuer les couleurs de document (le merger de L4
  précédait les couleurs).
- L'identifiant de pack devient `jo.forge.lsp.engine.xml` (nouvelle
  identité du moteur, descripteur `version.properties` réécrit — `LoaderEngineXmlTest`
  porte l'assertion).
- Les tests `launcher/` de code-lsp (LauncherOptionsTest, LauncherSmokeTest,
  ProjetReelSessionTest : la distribution autonome `java -jar lspxml.jar`)
  renaîtront au lot L8 (l'empaquetage) ; `XmlLanguageServerProtocolTest`
  est repris par `AssemblageXmlTest` (server-xml) au vrai filage JSON-RPC.
- 262 tests portés verts (3 sauts honnêtes : plateforme SDK-gated ×1,
  corpus LayoutLib absent ×2) + 9 tests d'assemblage.
