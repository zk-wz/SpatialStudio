#!/usr/bin/env bash
# Render with the Guest's system font stack without opening a window.
set -eu
output=$(mktemp "${HOME}/font-proof-XXXXXXXX.png")
pango-view --no-display --pixels --margin=28 --background='#f2f4f6' --foreground='#132942' --spacing=12 --font='sans-serif 24' --markup --text='<b>SpatialStudio　系统字体与符号　·　Pango</b>
A B　·　A B　·　A　B　　飞书 10:30 会议室 A　　¥1,299.00
<span font_family="monospace">│12345678│ ABCD   │     
│中文对齐│ 0123   │ ┌──┬──┐</span>
数字与表情　0123456789 # *　1️⃣ 2️⃣ #️⃣　❤︎ ❤️　👍🏽 👩‍💻 🇨🇳 ✅
<span font_family="math">∀ x ∈ ℝ　∑ ∫ √ ∞ ≈ ≠ ≤ ≥　α β π　⇒ ⇔ ⊥　① ② ③</span>
<span lang="zh-cn">简体 骨直</span>　<span lang="zh-tw">繁體 骨直</span>　<span lang="zh-hk">香港 骨直</span>　<span lang="ja">日本語 骨直</span>　<span lang="ko">한국어 骨直</span>
多语言　العربية　עברית　ไทย　हिन्दी　বাংলা　Tiếng Việt　Ελληνικά　Русский
扩展文字　မြန်မာ　ខ្មែរ　བོད་ཡིག　ᠮᠣᠩᠭᠣᠯ' --output="$output"
printf '%s\n' "$output"
