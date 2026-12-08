# ADR 0003 — Politique de validation : erreurs bloquantes, avertissements tolérés, notes

## Contexte

`workspace-model` est un contrat entre des producteurs (Forge, le script
Gradle, la main de l'utilisateur) et des consommateurs (les serveurs LSP).
La validation doit rejeter les fichiers réellement inutilisables avec des
messages **clairs et localisés** (français), tout en restant tolérante aux
évolutions ascendantes : « champs inconnus ignorés » (prompt §5.1). Une
gradation était nécessaire : tout-rejeter rendrait le serveur inutilisable
dès une nouveauté du générateur ; tout-accepterait masquerait des modèles
incohérents.

## Options

1. Une seule gravité (valide/invalide) — simple mais binaire : un chemin
   relatif dans un champ optionnel tuerait tout le modèle.
2. Trois niveaux — **erreur** (le fichier est refusé), **avertissement**
   (le fichier est accepté, le problème est signalé), **note**
   (information : champs inconnus, éléments réservés) — c'est la
   « dégradation honnête » du prompt §3 appliquée au contrat.
3. Validation par le schéma JSON seul — impersonnelle (messages en
   anglais du validateur, pas de règles croisées comme `dependsOn`
   qui doit exister).

## Décision

- La **validation sémantique** vit dans la bibliothèque Kotlin
  (`ModelValidator`), messages en **français**, chaque problème portant
  un **pointeur JSON** (`/modules/2/dependencies/modules/0/module`) et une
  gravité.
- **ERREUR** (fichier refusé) : `schemaVersion` absente/mal formée/majeure
  inconnue, chemin non absolu ou traversant (`..`) ou à antislash dans les
  champs de chemin, `id` de module dupliqué ou mal formé, `kind` inconnu,
  référence `dependsOn` ou `dependencies.modules[].module` qui ne résout
  pas, `variant.active` absente, `namespace` absent pour un module
  Android, doublon de nom de source set, `severity` inconnue dans
  `diagnostics`.
- **AVERTISSEMENT** (accepté, signalé) : `variant.active` absente de
  `available`, `minSdk > targetSdk`, SHA-256 mal formé dans `freshness`,
  `generatedAt` non ISO-8601, `module.dir` hors de `workspaceRoot`
  (légitime en build composite), `kind: kotlin-multiplatform` (réservé),
  `aar-exploded` sans `classes`, module référencé dans `diagnostics`
  inconnu.
- **NOTE** : champs inconnus rencontrés (ignorés, comptés, jamais bloquants).
- La langue des messages est isolée dans un objet unique (`Messages`) ;
  le français est livré, l'anglais pourra s'ajouter sans toucher aux
  règles.
- Le **schéma JSON** (`workspace-model.schema.json`) reste la référence
  structurelle pour les outils tiers (Forge le vendore) ; il est vérifié
  en test contre les 6 échantillons golden, mais c'est la bibliothèque
  qui fait autorité côté serveur (ADR 0002 : DOM explicite).

## Conséquences

- Un modèle peut être accepté avec avertissements : le serveur affichera
  ces avertissements au chargement (diagnostic d'information) — dégradation
  honnête, jamais silencieuse.
- La frontière erreur/avertissement est un engagement de contrat : la
  déplacer exige une ADR et une mise à jour de `docs/workspace-model.md`.
- `forge-lsp model validate` sort 0 (valide, éventuellement avec
  avertissements), 1 (erreurs de validation), 2 (usage/lecture).
