#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C
umask 022

# Limit every generated tree and its input rules to a known image layout.
case "${1:-}" in
  ml)
    defaults=/app/default-prompts
    destination=/app/prompts
    asset_dir=prompts
    ;;
  apache)
    defaults=/opt/twill/default-skills
    destination=/var/www/html/scripts/llm-api/tools/skills
    asset_dir=skills
    ;;
  *)
    printf 'Usage: %s {ml|apache}\n' "$0" >&2
    exit 2
    ;;
esac
readonly defaults destination asset_dir
readonly root=/opt/twill/customizations
# Keep this list aligned with the installer's canonical template mapping.
readonly -a bundled_types=(board clinic-rules-compliance-2 personal product-dev school)

fail() {
  printf 'Error: %s preparation: %s\n' "$asset_dir" "$1" >&2
  exit 1
}

# Reject redirects at each path that startup may write.
ensure_directory() {
  local path="$1"
  [[ ! -L "$path" ]] || fail "Expected a directory at $path."
  if [[ ! -e "$path" ]]; then
    mkdir -p -- "$path" || fail "Cannot create directory $path."
  fi
  [[ -d "$path" && ! -L "$path" ]] || fail "Expected a directory at $path."
}

# Publish a complete template without replacing an existing file.
seed_template() (
  local type_id="$1" type_dir="$root/$1"
  local template="$type_dir/customization.json" temporary
  [[ ! -L "$template" && ( ! -e "$template" || -f "$template" ) ]] ||
    fail "Expected a regular file at $template."
  [[ ! -e "$template" ]] || return 0

  temporary=$(mktemp -- "$type_dir/.customization.json.XXXXXXXX")
  trap 'rm -f -- "$temporary"' EXIT
  cp -- "/opt/twill/lifecycle/$type_id.customization.json" "$temporary"
  chmod 644 -- "$temporary"
  if ! mv -nT -- "$temporary" "$template"; then
    [[ -f "$template" && ! -L "$template" ]] || fail "Cannot seed $template."
  fi
  [[ -f "$template" && ! -L "$template" ]] || fail "Expected a regular file at $template."
)

# Seed only the assets owned by this service. A nonempty folder is operator-owned.
seed_assets() (
  local type_id="$1"
  local assets="$root/$type_id/$asset_dir" image_assets="$defaults/$type_id" entries
  ensure_directory "$assets"
  shopt -s nullglob dotglob
  entries=("$assets/"*)
  (( ${#entries[@]} == 0 )) || return 0

  [[ -d "$image_assets" && ! -L "$image_assets" ]] || fail "Expected image defaults at $image_assets."
  entries=("$image_assets/"*)
  if (( ${#entries[@]} > 0 )); then
    cp -an -- "${entries[@]}" "$assets/"
  fi
)

supported_file() {
  case "$asset_dir/$1" in
    prompts/*.txt|prompts/*.json|skills/*.md|skills/system-prompt.txt) return 0 ;;
    *) return 1 ;;
  esac
}

# Add a type only when at least one eligible file will be linked.
apply_type_overrides() {
  local type_dir="$1" type_id input_dir output_dir input filename
  type_id="${type_dir##*/}"
  [[ "$type_id" =~ ^[A-Za-z0-9_-]+$ && -d "$type_dir" && ! -L "$type_dir" ]] || return 0
  input_dir="$type_dir/$asset_dir"
  [[ -d "$input_dir" && ! -L "$input_dir" ]] || return 0
  output_dir="$staged/$type_id"

  for input in "$input_dir"/*; do
    [[ -f "$input" && ! -L "$input" ]] || continue
    filename="${input##*/}"
    supported_file "$filename" || continue
    if [[ ! -d "$output_dir" ]]; then
      mkdir -- "$output_dir"
    fi
    [[ ! -L "$output_dir" ]] || fail "Unexpected link at $output_dir."
    ln -sfnT -- "$input" "$output_dir/$filename"
  done
}

[[ -d "$root" && ! -L "$root" ]] || fail "Expected the customization mount at $root."
[[ -d "$defaults" && ! -L "$defaults" ]] || fail "Expected image defaults at $defaults."
for type_id in "${bundled_types[@]}"; do
  ensure_directory "$root/$type_id"
  if [[ "$asset_dir" == skills ]]; then
    seed_template "$type_id"
  fi
  seed_assets "$type_id"
done

# Build beside the destination so publishing uses a same-filesystem rename.
staged=$(mktemp -d -- "${destination%/*}/.twill-${asset_dir}.XXXXXXXX")
trap 'rm -rf -- "$staged"' EXIT
cp -a -- "$defaults/." "$staged/"
chmod 755 -- "$staged"
for type_dir in "$root"/*; do
  apply_type_overrides "$type_dir"
done

# The application has not started. Only the fixed container-local tree is removed.
rm -rf -- "$destination"
mv -T -- "$staged" "$destination"
