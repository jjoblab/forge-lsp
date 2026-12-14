# ADR 0016 — Le contrat commun des requêtes expérimentales (le Go-to-Super sert les moteurs assemblés)

- **Date** : 2026-12-15 (chantier B de l'éditeur — « Goto : Super,
  cibles de bibliothèque, onglets »)
- **Statut** : acceptée

## Contexte

Le Go-to-Super vivait DANS le moteur Java (`textDocument/superDefinition`,
fiche 054 — `ServiceExperimental`, `TargetSuperRpc`) et DANS la session
Kotlin (`KotlinLanguageSession.superDefinition`, fiche 052 — ADR 0210 de
code-lsp) — mais le CLIENT (l'éditeur Pigma) ne parle qu'au SERVEUR
ASSEMBLÉ (`ForgeLspServer`) : lsp4j n'y découvrait AUCUNE des deux, la
requête revenait nulle en silence (le « Unsupported request method » de
l'incident appareil du 30/10/2026, dans sa variante silencieuse).

## Options

1. **Chaque moteur expose son service en second service local du
   lanceur** — rejeté : `Launcher.Builder.setLocalService` n'accepte
   qu'un service par lanceur ; `setLocalServices` existe mais le
   routage par langage (ADR 0007) vivrait alors HORS du serveur, chez
   chaque hôte.
2. **Le client caste le proxy distant en l'interface du moteur Java**
   — rejeté : le client devrait dépendre d'`engine-java` (la dépendance
   interdite par l'ADR 0001 côté assemblage) et le Kotlin resterait
   muet.
3. **LE CONTRAT COMMUN dans lsp-core** : une interface
   `ExperimentalRequests` (`textDocument/superDefinition`,
   `textDocument/decompiledSource`) portée par `ForgeLspServer`, qui
   ROUTE au service de documents du LANGAGE du document (super) ou à
   TOUS les moteurs vivants (décompilation, chacun son tour).

## Choix

L'option 3 — les DTO du fil (`SuperTargetWire` : `path`/`start`/`end`/
`label`) vivent UNE fois dans lsp-core, les moteurs les implémentent :
le Java par ALIAS de type (ses DTO historiques, verrouillés par les
tests de fiche 054, gardent leurs noms de champs — le fil ne change
PAS), le Kotlin en mappant `TargetSuperKotlin` (URI + offsets du nom +
libellé picker).

**La clé du fil côté client (le diagnostic du chantier)** : le typage
des RÉPONSES se résout dans le lanceur du CLIENT par ses INTERFACES
DISTANTES — un proxy d'interface seul (`ServiceEndpoints
.toServiceObject`) laisse la réponse NON TYPÉE (null silencieux). Le
lanceur du client porte donc les DEUX contrats (`LanguageServer` +
`ExperimentalRequests`) ; l'éprouveur
`ExperimentalRequestsTest` fige ce montage, tubes croisés compris.

## Conséquences

- L'annonce passe par `experimental.superDefinitionProvider` (le
  miroir exact de l'annonce Java existante) : le Kotlin l'annonce
  désormais, l'éditeur y conditionne son entrée de menu.
- La décompilation Kotlin rend honnêtement `null` (l'étage 1 ne porte
  aucun décompilateur) — le client dit son message, jamais un contenu
  inventé ; la stratégie de décompilation embarquable reste un choix à
  venir (l'ADR du prompt de l'éditeur la diffère).
- Un moteur SANS le contrat répond la liste vide / la source nulle —
  jamais l'exception (la convention I9).
