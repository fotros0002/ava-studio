# Export & Share formats

This document specifies the exact on-disk formats produced by the
export/share feature (Issue #7 section F). All builders live in
`core/export/TextExportBuilder.kt` (pure Kotlin, JVM-tested) and
`data/files/TranscriptExporter.kt` (SAF + share intents).

## TXT (`.txt`)

- Encoding: UTF-8, no BOM.
- Content: the transcript display text only (`editedText` when present,
  otherwise the immutable engine `rawText`). No metadata is injected.
- Line order and RTL content are preserved byte-for-byte.

## Markdown (`.md`)

- Optional metadata block (default ON): a fenced block with
  `title` / `created` (ISO-8601) / `duration_ms` / `language` /
  `engine` / `engine_version`.
- Body: the display text with **structural escaping only** — lines that
  would otherwise be parsed as Markdown structure (`#` headings, `>`
  blockquotes, `-`/`*`/`+` bullet markers, `1.`/`1)` ordered markers,
  ` ``` ` fences) have their marker escaped so the spoken words stay
  literal text. Line breaks are preserved with hard line breaks
  (two trailing spaces).

## DOCX (`.docx`)

- Minimal valid OOXML package written with `java.util.zip` — **no third
  party dependency** was added (keeps the GPL dependency footprint
  unchanged).
- Parts: `[Content_Types].xml`, `_rels/.rels`, `word/document.xml`,
  `docProps/core.xml`.
- Every paragraph carries `<w:bidi/>` + right alignment and every run
  carries `<w:rtl/>`, so Persian text renders RTL in Word and
  LibreOffice. Metadata paragraphs are italic 9pt, body 12pt.
- Text nodes are XML-escaped (`& < > " '`).

## Audio + text bundle (ZIP)

Share action «صوت+متن» builds `«title».zip` with:

```
audio/<original-archive-file>
transcript.txt
transcript.md
transcript.docx
metadata.json
```

`metadata.json` fields: `title`, `language`, `engine`, `engineVersion`,
`createdAt` (epoch ms), `durationMs`, `audioChecksum` (SHA-256 of the
archived audio, null when unavailable), `hasTimestamps`.

## Sharing

- **متن**: `ACTION_SEND` `text/plain` with `EXTRA_TEXT`.
- **فایل**: `ACTION_SEND` with the export file through FileProvider
  (content URI, `FLAG_GRANT_READ_URI_PERMISSION` — never `file://`).
- **صوت+متن**: the ZIP bundle through FileProvider.

## Validation rules

- After writing an export through SAF the file is re-opened and its
  length is verified against the source bytes; DOCX files are additionally
  re-opened as ZIP to prove archive integrity.
- Export file names are sanitized (`core/export/TextExportBuilder
  .sanitizeFileName`): path/illegal characters become `_`, control
  characters are removed, names longer than 120 characters are trimmed.

## Privacy

No transcript text is written to logs by the export/share code path.
