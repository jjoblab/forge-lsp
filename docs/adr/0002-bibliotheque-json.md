# ADR 0002 — Bibliothèque JSON : DOM kotlinx-serialization-json, sans codegen

## Contexte

Le lot L1 livre `workspace-model` : lecture, validation, écriture et
migrations du modèle d'espace de travail en JSON. Le schéma de dépendance
(ADR 0001, prompt §4.2) impose que `workspace-model` ne dépende de rien,
« sauf une bibliothèque JSON ». Trois familles s'offraient :

1. `kotlinx-serialization-json` en mode **codegen** (plugin
   `kotlinx-serialization` + annotations `@Serializable`) ;
2. `kotlinx-serialization-json` en mode **DOM** (`JsonElement`/`JsonObject`,
   conversion explicite vers des data classes écrites à la main) ;
3. `gson` (embarqué transitivement par lsp4j, déjà présent dans la famille
   de dépôts).

Le contrat exige des comportements fins : **champs inconnus ignorés** (mais
comptés pour l'information), **messages d'erreur localisés avec pointeur
JSON** (`/modules/3/dir`), **écriture déterministe** (tri des listes, ordre
de clés stable — les golden doivent être octet-stables), et lecture
tolérante pour la compatibilité ascendante.

## Options

- *Codegen* : élégant mais le plugin s'ajoute au build, les messages
  d'erreur sont ceux du framework (anglais, sans pointeur exploitable),
  le contrôle fin des champs inconnus et du tri passe par des hooks
  (``@JsonNames``, serializers personnalisés) qui compliquent exactement
  la partie qui doit rester simple et auditable.
- *gson* : réflexion à l'exécution, comportement sur ART moins maîtrisé
  pour des data classes Kotlin (constructeurs, `null` par défaut), et
  coupler le contrat neutre à la bibliothèque de transport de lsp4j
  créerait une dépendance de convenance.
- *DOM* : parsing délégué à la bibliothèque (robuste, éprouvée), mais
  **toute** la sémantique (champs requis, types, inconnus, tri, erreurs)
  vit dans notre code, testable ligne par ligne. Pas de plugin, pas de
  codegen, pas de réflexion.

## Décision

`workspace-model` dépend de `org.jetbrains.kotlinx:kotlinx-serialization-json-jvm`
**en mode DOM uniquement** : version **1.9.0** (épinglée — même version que
code-lsp ; compatible avec la lecture des métadonnées Kotlin 2.2, la
toolchain du dépôt étant Kotlin 2.2.10). Aucun plugin de sérialisation,
aucune annotation `@Serializable`, aucune réflexion : les types du modèle
sont des data classes Kotlin écrites à la main, converties explicitement
depuis/vers `JsonObject`.

## Conséquences

- Le nombre de dépendances ne change pas (une seule, sans transitif
  lourd) ; compatible ART après dexage (kotlin-stdlib déjà présent).
- L'ordre des clés à l'écriture et le tri des listes sont garantis par
  notre `ModelWriter`, pas par une convention de framework.
- Chaque champ nouveau du schéma = une ligne de conversion à écrire et à
  tester : coût volontaire, il rend visible toute évolution du contrat.
- L'ajout d'une langue (EN) aux messages ne touchera pas cette couche
  (voir ADR 0003).
