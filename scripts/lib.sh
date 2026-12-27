# 取得したファイルのSHA-256を照合する。違えば消して止める
verify() {
  local expected=$1 file=$2 actual
  actual=$(shasum -a 256 "$file" | cut -d' ' -f1)
  if [ "$actual" != "$expected" ]; then
    rm -f "$file"
    echo "チェックサムが違います: $file" >&2
    echo "  期待 $expected" >&2
    echo "  実際 $actual" >&2
    exit 1
  fi
}

# fetch <sha256> <保存先> <URL> [書庫の中のファイル名]
fetch() {
  local sha=$1 dest=$2 url=$3 member=${4:-}
  if [ -f "$dest" ] && [ "$(shasum -a 256 "$dest" | cut -d' ' -f1)" = "$sha" ]; then return; fi
  mkdir -p "$(dirname "$dest")"
  echo "取得 $dest"
  if [ -n "$member" ]; then
    curl -fsSL --retry 3 "$url" | tar xjO "$member" > "$dest.part"
  else
    curl -fsSL --retry 3 -o "$dest.part" "$url"
  fi
  verify "$sha" "$dest.part"
  mv "$dest.part" "$dest"
}
