# Matrice de parité avec `code-lsp`

> Une ligne par fonctionnalité × langage. « Spéc. » = le test (ou la suite)
> de `code-lsp` qui la définit — repris et adapté aux paquets de forge-lsp.
> « État » : `à porter` / `porté` (tests verts) / `amélioré` (au-delà de la
> parité) / `abandonné` (avec la raison — jamais silencieusement).
> La CI complète cette table au fil des lots ; elle est publiée dans le
> rapport final (L11).

## Java (`engine-java` ← `lsp-java/moteur`)

| Fonctionnalité | Priorité (§7.1) | Spéc. code-lsp | État |
|---|---|---|---|
| initialize / shutdown, cycle de vie | P0 | cycle de vie = lsp-core (L2, 16 tests) ; l'adaptateur s'installe sans lui | porté (L4 : ADR 0007) |
| Synchronisation de documents (incrémentale) | P0 | StatesDocuments repris (plein texte copy-on-write + époques) ; DoubleBufferTest reporté (traversait protocol.LspConverter — à réécrire contre l'adaptateur) | porté (L4) |
| Diagnostics (ECJ complet, sévérités) | P0 | 104 suites du cahier portées vertes (fiches 001–066, cohérence P1–P8) ; publication push débouncée + pull 3.17 testés à l'assemblage | porté (L4 : 677 tests) |
| Complétion | P0 | suites completion/ portées (fiches 036/043/044/050/053…) ; servie par le vrai protocole à l'assemblage | porté (L4) |
| Hover, signature help | P0 | suites hover/, signature/ portées | porté (L4) |
| definition / declaration / typeDefinition | P0 | navigation/ portée (superDefinition, cibles binaires jdt://) | porté (L4) |
| references / documentSymbol / workspaceSymbol | P0 | navigation/ (usages, QueryExecutor) + SymbolsSpace/SymbolsDocument repris | porté (L4) |
| rename, code actions, imports | P1 | rename/ (collisions typées AVANT écriture), codeactions/ (ModCommand), imports/ portés ; href G-023 reporté à l'adaptateur | porté (L4) |
| semantic tokens, inlay hints, folding | P1 | coloring/, inlay/, folding/ portés | porté (L4) |
| Index persistant des dépendances | P0 | CIDX retiré de code-lsp → code NEUF IndexJarPersistant (ADR 0007) : cache disque versionné, 0 re-scan au 2e démarrage, invalidation par empreinte, membersStatic à la demande | porté (L4 : 6 tests) |
| Classes Android (R, BuildConfig, ViewBinding) | P0 | androidproject/ porté (classes light V-B) ; scénarios modèle→moteur testés à l'assemblage : R + BuildConfig + ViewBinding + plateforme (SDK-gated) | porté (L4) |

## Kotlin (`engine-kotlin` ← `lsp-kotlin/moteur`, étage 1)

| Fonctionnalité | Priorité | Spéc. code-lsp | État |
|---|---|---|---|
| Grammaire vendorée (analyse tolérante) | P0 | fiches 010–013 portées (ParseurKotlin, façade Kt, tolérance aux fautes) + digeste structurel RE-SIGNÉ contre le corpus forge-lsp (583 fichiers) | porté (L6 : ADR 0009, 638 tests) |
| Résolveur étage 1 (symboles, types sûrs) | P0 | fiches 006/008/009/015–053 (index des appelables, résolution, typage, occurrences prouvées) portées | porté (L6) |
| Diagnostics SÛRS seuls (rien d'inventé) | P0 | P1–P9 (cohérence : zéro faux positif sur corpus, vrais positifs par mutation, équivalence de chemins, résistance à la frappe) + DiagnosticsElargis portés ; when non exhaustif publié au vrai protocole (assemblage) | porté (L6) |
| Complétion, hover, navigation | P0 | fiches 043/045/047/051–053 (complétion contextuelle/membre/intelligente, hover riche, navigation super/types) portées ; complétion membre servie au vrai protocole (assemblage) | porté (L6) |
| Formatage (formatter, styles, plages, à la frappe) | P0 | fiches 014/019 portées (pliage, formateur) | porté (L6) |
| Métadonnées Kotlin du classpath (kotlin-metadata-jvm) | P1 | fiches 002–005 (décodeur @Metadata, lecteur raw, typealias kotlinx) portées — kotlinx-metadata-jvm 2.2.10 en dépendance | porté (L6) |
| Compose ( @Composable, lambdas à receveur) | P1 | fiches 025/033 (reproduction Compose, coroutines réelles) + TestUserAndroidCompose (protocole — REPORTÉ avec la suite protocole) | porté (L6, scénario utilisateur reporté) |
| Cross-language Kotlin ↔ Java (index commun) | P1 | — (décision d'architecture : les moteurs ne se connaissent PAS — l'index commun est le MODÈLE, chaque moteur indexe son classpath) | hors périmètre (par conception) |
| Oracle K2 (banc de fidélité) | P1 | BenchFideliteK2 porté (faux positifs à ZÉRO asserté, faux négatifs baselinés signés — sous-processus kotlin-compiler-embeddable, test seul) | porté (L6) |
| Étage 2 : diagnostics faisant autorité (§7.4) | P0 | le germe ModeProfondK2 (ADR 0124 option 2) devient SERVICE (lot L9, ADR 0011) : OracleK2 en sous-processus + décorateur de l'étage 1, `--no-k2` consommé, budget du fils, fumée depuis la DISTRIBUTION déployée | porté (L9 : 17 tests oracle + 3 assemblage, dont la compilation réelle) |
| Classes synthétiques Android (R, BuildConfig, ViewBinding) | P0 | AndroidRealKotlinTest + fiches 039/040 portées (racines du modèle → scan dédié `build/generated`, namespace du build) | porté (L6) |
| Renommage, actions de code, imports | P1 | P5/P7 (cycle quickfix, rename) + chantiers A–L (auto-import, organise imports, extractions, inline) portés côté session | porté (L6) |
| Suites protocole (cas dorés, chantiers A/F/K/L, styles, utilisateur Compose) | P1 | protocol/ (10 fichiers) éprouvaient `ServerLanguageKotlin` en direct | reporté (à réécrire contre l'adaptateur — miroir du report L4) |
| Distribution autonome `java -jar lspkotlin.jar` | P0 | launcher/ (3 fichiers : options, fumée, banc projet réel) | porté (L8) : `forge-lsp-kotlin` — options §9 + `--aide`/`--version`, fumée SOUS-PROCESSUS de la distribution déployée (version, usage code 2, initialize→didOpen→diagnostics→shutdown→exit code 0), pack ART dexé ; le banc projet réel complet reste L11 (la fumée en tient lieu à échelle fixture) |

## XML (`engine-xml` ← `lsp-xml/moteur`)

| Fonctionnalité | Priorité | Spéc. code-lsp | État |
|---|---|---|---|
| XML générique : analyse tolérante (parseur écrit main) | P0 | ParseurXmlTest, DomXml, corpus LayoutLib (auto-skip sans dépôt frère) portés | porté (L5 : ADR 0008, 262 tests) |
| Complétion (balises, attributs, valeurs `@type/`, entrées values) | P0 | CompletionXmlTest + 5 suites contributeurs portées ; servie au vrai protocole (AssemblageXmlTest) | porté (L5) |
| Formatage (ré-indentation bornée, plages) | P0 | FormatXmlTest, StyleFormattingXmlTest, FormattingRangeSelectionXmlTest portés | porté (L5) |
| Schémas XSD/DTD, validation | P1 | — (code-lsp :xml n'en a PAS — parseur tolérant maison, PAS de Lemminx/XSD, décision X1) | hors périmètre (décision d'origine conservée) |
| Android : layouts, values (styles/couleurs/chaînes) | P0 | ReglesLayout/ReglesValues + IndexResources (racines res du modèle) portés | porté (L5) |
| Android : manifeste, navigation, drawable, menu | P1 | ReglesManifest + CompletionMenus/Navigation/Drawables/Animations/Animateurs/Transitions portés | porté (L5) |
| Références `@id/`, `@string/`, `@style/`, `?attr/` | P0 | ReglesReferences, ReferencesXmlTest (×2), SessionP3Test portés ; résolution/inconnue testée à l'assemblage | porté (L5) |
| Renommage borné d'une ressource (`values` + documents ouverts) | P2 | RenameXmlTest, rangeRenamable/rename portés ; prepareRename + rename testés à l'assemblage | porté (L5) |
| Liens vers les classes de vues personnalisées | P1 | garde X4 par `VueNomsJars` (FQCN des jars du modèle — code neuf, le pont forge-bridge ne se porte pas) | porté (L5, adapté) |
| Couleurs, sélection, édition liée, pliage, symboles, surlignage, survol, définitions, correctifs | P1 | suites session/ rules/ resolution/ symbols/ folds/ portées ; capacités annoncées = servies (matrice honnête testée à l'assemblage) | porté (L5) |
| Distribution autonome `java -jar lspxml.jar` | P0 | LauncherOptionsTest, LauncherSmokeTest, ProjetReelSessionTest (banc projet réel en sous-processus) | porté (L8) : `forge-lsp-xml` — fumée sous-processus (version, usage, session complète avec découverte du modèle), pack ART dexé ; le banc projet réel complet reste L11 |

## Socle (`lsp-core`)

| Fonctionnalité | Priorité | Spéc. code-lsp | État |
|---|---|---|---|
| Transport stdio / socket, framing Content-Length | P0 | à recenser | à porter |
| UTF-16 conforme, versions de documents | P0 | à recenser | à porter |
| Annulation coopérative, priorités, debouncing | P0 | à recenser | à porter |
| Système de fichiers virtuel (jars, jrt:, android.jar) | P0 | à recenser | à porter |
| Budget mémoire, éviction LRU, mode basse mémoire | P0 | à recenser | à porter |

---

Le recensement exact des suites de tests (le chiffre « 890/690/283 » du
README de code-lsp, suite par suite) se fait au moment du portage de chaque
lot moteur — chaque ligne reprend alors le nom de la suite source et le
nom de la suite portée.
