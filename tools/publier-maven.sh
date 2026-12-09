#!/usr/bin/env bash
# publier-maven.sh — régénère la branche « maven » de forge-lsp (lot L13, ADR 0013).
#
# La branche maven n'est PAS du code source : c'est un dépôt Maven servi en
# lecture anonyme par GitHub (raw.githubusercontent.com/jjoblab/forge-lsp/maven/),
# pour que l'hôte unique (joide) construise SANS cloner forge-lsp — le
# précédent du dépôt frère forge. Neuf modules, groupe jo.forge.lsp, à la
# version du dépôt.
#
# Usage (depuis la racine, main à jour) :
#   tools/publier-maven.sh                # publie et pousse origin maven
#   tools/publier-maven.sh --sans-pousser  # publie en local, la branche reste à relire
set -euo pipefail

RACINE=$(cd "$(dirname "$0")/.." && pwd)
cd "$RACINE"

# La version du dépôt (allprojects { version = "…" } du build racine).
VERSION=$(rg -oN 'version = "[0-9][0-9a-zA-Z.+-]*"' build.gradle.kts | head -1 | cut -d'"' -f2)
if [ -z "$VERSION" ]; then
  echo "✗ version introuvable dans build.gradle.kts" >&2
  exit 1
fi
echo "→ version publiée : $VERSION"

POUSSER="vrai"
if [ "${1:-}" = "--sans-pousser" ]; then
  POUSSER="faux"
fi

echo "→ assemblage des neuf publications vers build/maven-staging"
./gradlew --no-daemon \
  :workspace-model:publishHotePublicationToStagingRepository \
  :provider-api:publishHotePublicationToStagingRepository \
  :provider-static:publishHotePublicationToStagingRepository \
  :provider-file:publishHotePublicationToStagingRepository \
  :lsp-core:publishHotePublicationToStagingRepository \
  :server-common:publishHotePublicationToStagingRepository \
  :engine-java:publishHotePublicationToStagingRepository \
  :engine-kotlin:publishHotePublicationToStagingRepository \
  :engine-xml:publishHotePublicationToStagingRepository

STAGING="$RACINE/build/maven-staging"
if [ ! -d "$STAGING/jo/forge/lsp" ]; then
  echo "✗ staging vide : $STAGING" >&2
  exit 1
fi

# Un clone propre de CE dépôt — l'URL d'origine (et son éventuel jeton) reste
# dans la configuration git, jamais dans ce script ni dans la branche publiée.
TRAVAIL=$(mktemp -d)
trap 'rm -rf "$TRAVAIL"' EXIT
git clone --quiet --no-hardlinks "$RACINE" "$TRAVAIL/depot"
git -C "$TRAVAIL/depot" remote set-url origin "$(git -C "$RACINE" remote get-url origin)"

# Branche orpheline : ni historique, ni sources — uniquement le dépôt Maven.
git -C "$TRAVAIL/depot" checkout --quiet --orphan maven
git -C "$TRAVAIL/depot" rm -r --quiet --force . >/dev/null 2>&1 || true
mkdir -p "$TRAVAIL/depot/jo/forge/lsp"
cp -r "$STAGING/jo/forge/lsp/." "$TRAVAIL/depot/jo/forge/lsp/"

cat > "$TRAVAIL/depot/README.md" <<EOF
# Branche \`maven\` — le dépôt Maven de forge-lsp

Cette branche n'est **pas du code source** : c'est un dépôt Maven servi en
lecture anonyme par GitHub (\`raw.githubusercontent.com\`), pour que l'hôte
unique — **joide**, l'IDE Android — construise sans cloner ni publier
forge-lsp localement (le précédent du dépôt frère forge).

- Artefacts servis : \`jo.forge.lsp:{workspace-model, provider-api,
  provider-static, provider-file, lsp-core, server-common, engine-java,
  engine-kotlin, engine-xml}\` — les BIBLIOTHÈQUES que l'hôte assemble
  lui-même (ADR 0013). **$VERSION** : $(date +%d/%m/%Y).
- ecj-art n'est PAS entraîné (compileOnly côté moteur) : l'hôte l'ajoute
  explicitement (\`com.github.jjoblab.forge:ecj-art:3.40.0-1\`, JitPack).
- EXCLUS : les server-* (distributions assemblées, pas des bibliothèques),
  engine-kotlin-k2 (55 Mo de compilateur — l'hôte provisionne l'étage 2),
  provider-gradle (bureau), testing (harnais).
- Régénérer : \`tools/publier-maven.sh\` depuis le main de forge-lsp.

## Consommer depuis Gradle

\`\`\`kotlin
repositories {
    maven(url = "https://raw.githubusercontent.com/jjoblab/forge-lsp/maven/") {
        content { includeGroup("jo.forge.lsp") }
    }
}
dependencies {
    implementation("jo.forge.lsp:lsp-core:$VERSION")
    implementation("jo.forge.lsp:server-common:$VERSION")   // tire les providers transitivement
    implementation("jo.forge.lsp:engine-java:$VERSION")
    implementation("jo.forge.lsp:engine-kotlin:$VERSION")
    implementation("jo.forge.lsp:engine-xml:$VERSION")
}
\`\`\`
EOF

git -C "$TRAVAIL/depot" add -A
git -C "$TRAVAIL/depot" -c user.name="$(git -C "$RACINE" config user.name)" \
  -c user.email="$(git -C "$RACINE" config user.email)" \
  commit --quiet -m "maven: publication $VERSION — les bibliothèques de l'hôte unique (neuf modules, groupe jo.forge.lsp)"

if [ "$POUSSER" = "vrai" ]; then
  echo "→ poussée de la branche maven"
  # La branche est ORPHELINE : chaque publication la RECRÉE — dès la
  # deuxième, le push simple refuse (le journal L13 l'avait consigné :
  # « la poussée de la branche orpheline demande --force »). Le bail
  # est EXPLICITE : le clonage LOCAL ne transfère PAS les refs/remotes
  # du dépôt source (un bail sans valeur attendue ne trouve rien à
  # comparer — « stale info ») ; la sha attendue vient du dépôt de
  # travail, et si le distant a bougé depuis, la publication s'arrête.
  ATTENDU=$(git -C "$RACINE" rev-parse --verify -q refs/remotes/origin/maven || true)
  if [ -n "$ATTENDU" ]; then
    git -C "$TRAVAIL/depot" push --force-with-lease="maven:$ATTENDU" origin HEAD:maven
  else
    git -C "$TRAVAIL/depot" push origin HEAD:maven
  fi
  echo "✓ https://raw.githubusercontent.com/jjoblab/forge-lsp/maven/ servi à la $VERSION"
else
  echo "✓ publication assemblée dans $TRAVAIL/depot (non poussée — --sans-pousser)"
  echo "  la branche orpheline vit là : relire puis pousser à la main."
fi
