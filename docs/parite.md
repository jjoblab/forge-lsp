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
| Grammaire vendorée (analyse tolérante) | P0 | à recenser | à porter |
| Résolveur étage 1 (symboles, types sûrs) | P0 | à recenser | à porter |
| Diagnostics SÛRS seuls (rien d'inventé) | P0 | à recenser | à porter |
| Complétion, hover, navigation | P0 | à recenser | à porter |
| Métadonnées Kotlin du classpath (kotlinx-metadata-jvm) | P1 | à recenser | à porter |
| Compose ( @Composable, lambdas à receveur) | P1 | à recenser | à porter |
| Cross-language Kotlin ↔ Java (index commun) | P1 | à recenser | à porter |

## XML (`engine-xml` ← `lsp-xml/moteur`)

| Fonctionnalité | Priorité | Spéc. code-lsp | État |
|---|---|---|---|
| XML générique : analyse tolérante, complétion, formatage | P0 | à recenser | à porter |
| Schémas XSD/DTD, validation | P1 | à recenser | à porter |
| Android : layouts, values (styles/couleurs/chaînes) | P0 | à recenser | à porter |
| Android : manifeste, navigation, drawable, menu | P1 | à recenser | à porter |
| Références `@id/`, `@string/`, `@style/`, `?attr/` | P0 | à recenser | à porter |
| Renommage d'une ressource sur tous les fichiers | P2 | à recenser | à porter |
| Liens vers les classes de vues personnalisées | P1 | à recenser | à porter |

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
