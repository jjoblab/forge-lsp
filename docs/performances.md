# Performances — mesures de référence

> « Mesurer avant d'optimiser » : les cibles du prompt étaient
> PROVISOIRES jusqu'à la première mesure. Voici les mesures RÉELLES du
> dépôt (machine de développement, JDK 17) — à compléter par les lots
> suivants. Chaque chiffre cite le lot qui l'a produit.

## Le démarrage (lot L2)

| Mesure | Valeur (en processus, tubes croisés) | Cible du prompt |
|---|---|---|
| `initialize` (requête complète, capacités fusionnées, 3 moteurs) | **74 ms** | < 300 ms |

La règle tient : `initialize` ne fait AUCUN travail lourd — les moteurs
chargent leur grammaire/index en tâche de fond, jamais sur le chemin
d'initialisation.

## L'empreinte (lots L2, L8)

| Artefact | Empreinte |
|---|---|
| lsp4j + gson (jars) | 1,55 Mo |
| lsp4j + gson (dex min-api 26) | 0,70 Mo |
| Distribution `forge-lsp-java` (zip) | ~10 Mo (ECJ patché compris) |
| Distribution `forge-lsp-xml` (zip) | ~4 Mo |
| Distribution `forge-lsp-kotlin` (zip) | ~35 Mo (le compilateur K2 de l'étage 2 EMBARQUÉ, lot L9) |
| Distribution `forge-lsp` (zip, trois langues) | ~44 Mo |
| Packs ART (`*-art-<version>.zip`, d8 min-api 26) | 3,9–10,3 Mo de dex (le compilateur de l'étage 2 EXCLU — l'hôte le provisionne) |

## L'étage 2 Kotlin (lot L9)

| Mesure | Valeur (machine de développement, cache chaud) |
|---|---|
| Démarrage du sous-processus compilateur (JVM + frontal K2) | ~3–4 s par consultation |
| Un fichier sain (1 module, 1 fichier) | consultation complète ≈ 3 s |
| Le tas du sous-processus | borné `-Xmx` : 512 Mo (défaut), 256 Mo (`--low-memory` ou petit `--max-heap`) — le tas du SERVEUR n'y touche jamais |
| Interruption | délai par défaut 90 s, annulation à la sauvegarde suivante (destroyForcibly mesuré < 30 s au test) |

L'étage 2 ne se consulte qu'à la SAUVEGARDE (jamais le chemin de
frappe) ; les consultations se coalescent (délai 200 ms par défaut).

## La re-parse incrémentale (chantier E du plan de parité)

Le protocole : les CINQ plus gros `.kt` du dépôt, une frappe au milieu
de la PLUS GRANDE déclaration, trois re-parses par voie (machine de
développement, JDK 17) — la re-parse complète (« avant ») contre la
re-parse fenêtrée du chantier E (« après » : seule la déclaration qui
porte la frappe se re-parse, le reste de l'arbre est reporté).

| Fichier | Re-parse complète | Re-parse fenêtrée | Rapport |
|---|---|---|---|
| `engine-java/…/JavaEngine.kt` (148 K car.) | 61 ms | 5,4 ms | ×11 |
| `engine-java/…/ServiceDocumentsJava.kt` (119 K) | 136 ms | 10,9 ms | ×12 |
| `vendor/…/KotlinParsing.kt` (101 K) | 178 ms | 16,2 ms | ×11 |
| `engine-kotlin/…/SessionLanguageKotlinDocuments.kt` (85 K) | 210 ms | 21 ms | ×10 |
| `vendor/…/KotlinFlexLexer.kt` (80 K) | 349 ms | 54 ms | ×6,5 |

La preuve d'identité (corpus d'identité du chantier — un fichier du
dépôt sur trois, trois éditions par fichier) garantit que l'arbre
fenêtré égale la FORME de l'arbre complet : la vitesse ne déplace pas
un jeton.

## Ce qui reste à mesurer (suite)

- Premier diagnostic sur un fichier ouvert à FROID sur un module de
  500 fichiers (cible : < 2 s) — le banc projet réel des distributions
  reste le travail de suivi documenté (limites.md).
- Complétion p95 à chaud sur un module de 2 000 classes (cible :
  < 150 ms).
- Serveur Kotlin étage 1 sur un projet Android MOYEN : < 400 Mo (le
  budget mémoire exposé par `forgeLsp/workspace/status` est l'outil de
  la mesure).
