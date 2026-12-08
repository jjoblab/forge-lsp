# Limites connues — forge-lsp

> La dégradation honnête à l'écrit : ce que les serveurs ne font PAS
> encore, et pourquoi. Chaque limite pointe le lot qui la lève.

## Lot L2 (état courant)

| Limite | Détail | Levée par |
|---|---|---|
| Aucune fonctionnalité de langage | Le serveur L2 est VIDE : pas de complétion, diagnostics, navigation — `initialize` déclare uniquement la synchronisation incrémentale des documents. Les réponses null sont la réponse honnête du protocole. | L4 (Java), L5 (XML), L6 (Kotlin) |
| Contribution de capacités des moteurs | Le SPI `LanguageEngine` existe (assemblage, instantanés, arrêt) mais la déclaration de capacités par moteur n'est pas encore définie — ADR dédiée avec le premier moteur. | L4 |
| Index persistant | `SymbolIndex`/`CrossLanguageSymbolIndex` sont des CONTRATS ; la persistance (format versionné, invalidation par empreinte) vient avec le premier moteur qui l'implémente. | L4/L5 |
| Assemblage fournisseurs → serveur | Les fournisseurs (file, static) sont livrés et testés SEULEMENT en unitaire ; le choix discovery (file > static > conventions) vit dans `server-*`. | L8 |
| Transport | stdio et socket TCP local sont fournis ; tuyau nommé pas encore. | L8 |
| Empaquetage | Pas encore de jar exécutable ni de pack ART dexé (l'entrée CLI de `workspace-model` est provisoire). | L8 |
| Un seul espace de travail | `--workspace` unique par serveur (D5) ; `didChangeWorkspaceFolders` ignoré honnêtement. | — (décision) |
| Notebook | `NotebookDocumentService` non implémenté (défaut lsp4j : null). | — (hors périmètre prompt) |
| Étage 2 Kotlin | `--no-k2` est mémorisé, rien ne le consomme encore. | L9 |
| Reprise après crash d'un moteur | Les moteurs sont isolés (une exception dans `onSnapshot` est journalisée, n'abat pas le serveur) mais sans redémarrage automatique. | L8 |

## Décisions de périmètre assumées

- **`$/cancelRequest`** : intercepté nativement par lsp4j (`RemoteEndpoint`
  annule le future de la requête en attente) ; l'ordonnanceur réagit à
  l'annulation du future en posant le jeton coopératif — le travail
  s'arrête à son prochain point de coupure, réponse `-32800`.
- **Annulation de lsp4j vs registre interne** : `Scheduler.cancelRequest`
  (par id interne) reste disponible pour les annulations internes
  (rafraîchissement, tests) ; le chemin protocole ne dépend pas des ids.
- **Mode sans modèle** : les conventions détectent les racines standard
  mais ne PRÉTENDENT pas un `kind` Android (un manifeste vu sans
  `namespace` resterait un fait inventé) — information seulement.

## Mesures de référence (à confirmer par les lots suivants — §3 du prompt)

| Mesure | Valeur L2 (en processus, tubes croisés) | Cible |
|---|---|---|
| `initialize` (requête complète, capabilities) | **74 ms** | < 300 ms |
| Empreinte lsp4j+gson (jars / dex min-api 26) | 1,55 Mo / 0,70 Mo | couvert par budget serveur < 400 Mo |
