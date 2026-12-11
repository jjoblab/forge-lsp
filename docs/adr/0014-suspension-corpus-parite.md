# ADR 0014 — La suspension du corpus de parité (fiche 010)

- **Date** : 2026-12-11 (chantiers de parité Kotlin — plan
  `docs/plan-parite-kotlin.md`)
- **Statut** : acceptée, RÉVERSIBLE (réactivation planifiée)

## Contexte

Le plan de parité Kotlin ouvre une SÉRIE LONGUE de chantiers sur le moteur
(B2-B5, C3-C4, D, E, F, G, H) : chacun AJOUTE des fichiers `.kt` au
dépôt, et la fiche 010 (`Fiche010ParityCorpusDepotTest`) épingle le
digeste structurel de TOUS les fichiers `.kt` du dépôt dans une baseline
(`src/test/resources/parite/digeste-corpus.txt`). Chaque chantier vert
exige donc une re-signature de la baseline (621 fichiers et croissant) —
un va-et-vient bruyant qui noie le DIFF VRAIMENT INTÉRESSANT de chaque
revue (les preuves des chantiers) sous des centaines de lignes de
digeste déplacées par la seule AJOUT de fichiers.

La règle du dépôt (« zéro test désactivé sans ticket ») exige qu'une
suspension soit DOCUMENTÉE : c'est le rôle de cette ADR et de la limite
consignée dans `docs/limites.md`.

## Options

1. **Re-signer à chaque chantier** (statu quo) : bruit de revue
   maximal, risque d'habitude (« re-signer sans regarder ») — l'anti-pattern
   que la fiche 010 dénonce elle-même.
2. **Exclure les fichiers des chantiers du corpus** : une exclusion par
   motif ad hoc affaiblirait la couverture SILENCIEUSEMENT — rejeté.
3. **Suspendre la fiche 010 le temps de la série de chantiers** : le
   digeste baseline reste DANS le dépôt (prêt à re-signer), le test est
   désactivé `@Disabled` avec le motif et le ticket de réactivation —
   retenu.

## Décision

1. `Fiche010ParityCorpusDepotTest` est suspendue (`@Disabled`,
   motif « réactivation à la stabilisation du moteur — ADR 0014 ») :
   la classe reste compilée, la baseline `digeste-corpus.txt` reste
   dans les sources, la propriété `-Dparite.majBase=true --rerun-tasks`
   reste le chemin de re-signature.
2. La RÉACTIVATION se fait à la STABILISATION du moteur Kotlin
   (fin de la série de chantiers du plan de parité) : retirer
   `@Disabled`, re-signer la baseline en UNE fois, consigner le diff
   (la revue du diff est alors REPRÉSENTATIVE — chaque divergence doit
   s'expliquer par un chantier du plan).
3. Les AUTRES gardes restent VERTES : la fiche 011 (tolérance aux
   erreurs), le déterminisme du parseur (fiche 012) et le banc de
   fidélité K2 ne sont PAS touchés — seule la baseline du digeste du
   corpus est suspendue.

## Conséquences

- Le signal « une régression de grammaire déplace le digeste » est en
  sommeil sur le dépôt lui-même pendant la série de chantiers ; il
  demeure couvert par la fiche 011 et par les golden de complétion et
  de rangement (les preuves des chantiers).
- La réactivation est une étape EXPLICITE de clôture du plan de parité
  (une re-signature + une revue du diff complète).
- Le décompte « 621 fichiers » des commits antérieurs ne bouge plus :
  les chantiers suivants ne le citent plus.
