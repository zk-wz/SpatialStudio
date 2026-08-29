#!/usr/bin/env bash

TEST_CASE_REMOTE_MANIFEST='.remote-files'

validate_test_case_manifests() {
  local root="$1"
  local forbid_materialized_files="${2:-0}"
  local manifest line_number filename expected_size expected_sha url extra

  while IFS= read -r -d '' manifest; do
    line_number=0
    while IFS=$'\t' read -r filename expected_size expected_sha url extra; do
      ((line_number += 1))
      [[ -n "$filename" && "$filename" != \#* ]] || continue
      [[ "$filename" =~ ^[A-Za-z0-9._-]+$ && "$filename" != "$TEST_CASE_REMOTE_MANIFEST" ]] || {
        printf '远程文件清单路径非法：%s:%s: %s\n' "$manifest" "$line_number" "$filename" >&2
        return 1
      }
      [[ "$expected_size" =~ ^[0-9]+$ ]] || {
        printf '远程文件清单大小非法：%s:%s\n' "$manifest" "$line_number" >&2
        return 1
      }
      [[ "$expected_sha" =~ ^[0-9a-f]{64}$ ]] || {
        printf '远程文件清单 SHA-256 非法：%s:%s\n' "$manifest" "$line_number" >&2
        return 1
      }
      [[ "$url" == https://* && -z "$extra" ]] || {
        printf '远程文件清单 URL 或列数非法：%s:%s\n' "$manifest" "$line_number" >&2
        return 1
      }
      if ((forbid_materialized_files == 1)) && [[ -e "$(dirname "$manifest")/$filename" ]]; then
        printf '远程文件本体不能进入测试集源：%s/%s\n' \
          "${manifest%/*}" "$filename" >&2
        return 1
      fi
    done <"$manifest"
  done < <(find "$root" -type f -name "$TEST_CASE_REMOTE_MANIFEST" -print0 | sort -z)
}
