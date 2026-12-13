# Writing hex editor templates

A template is a plain-text `.hxt` file that teaches the app how to
decode a binary format. Templates live in the app's private files
directory under `templates/`; drop one there (or import it through
**Templates… → Import template**) and it appears in the Templates
sheet, is auto-detected on open when its magic matches, and feeds the
Structure pane.

Templates are line-based. Blank lines and lines starting with `#` are
comments. Keywords are case-insensitive.

## Header

The first few lines set template-wide options. All are optional except
`magic=`, which is required for auto-detection.

```
name=PNG image
id=png
magic=89 50 4E 47 0D 0A 1A 0A
le=false
```

| Line | Meaning |
| --- | --- |
| `name=` | Human-readable name shown in the Templates sheet. |
| `id=` | Short stable id; defaults to the filename. |
| `magic=` | Byte prefix the file must start with for auto-detection. Spaces, `:`, `-`, `,` are ignored. |
| `le=true` / `le=false` | Default endianness for numeric reads. Defaults to `true` (little-endian). |

## Fields

Everything after the header is parsed into `Field` rows for the
Structure pane. The cursor starts at offset `0` and advances by the
field's size after each read.

```
<type> <name> [size] ["Label"]
```

- `<type>` is one of the types below.
- `<name>` is a short identifier. The read value is stored under this
  name so later `loop`, `if`, `while`, `at` and `skip` directives can
  refer to it. Use letters, digits, and `_`.
- `<size>` is required for `str`.
- `"Label"` is what the Structure pane shows. Omit it to reuse `<name>`.

### Types

| Type | Width | Display |
| --- | --- | --- |
| `u8` `u16` `u32` `u64` | 1–8 B | unsigned decimal |
| `i8` `i16` `i32` `i64` | 1–8 B | signed decimal |
| `x8` `x16` `x32` `x64` | 1–8 B | unsigned, shown as `0x…` |
| `str <n>` | n B | Latin-1 string, trailing NULs trimmed |

Numeric reads honour the top-level `le=`.

### Padding

```
skip <n> ["Label"]
```

Advances the cursor by `n` bytes. With a label, it also emits a row in
the Structure pane so the gap is visible; without a label and with a
variable-size expression (see below), it silently advances.

## Groups

Groups are purely cosmetic — they bundle fields under a collapsible row
in the Structure pane.

```
group Header
  x32 magic "Magic"
  u16 version "Version"
end
```

Groups nest.

## Named values and expressions

Every numeric read with a `<name>` is stored in a scratch variable.
Later directives can take either a literal or a variable name as their
argument:

- Literals: decimal (`16`), hex (`0x10`), negative (`-4`, `-0x4`).
- Variables: the `<name>` of a previously read field.
- Reserved names: `cursor` (current file offset) and `filesize`.

Arithmetic is not supported — one value per expression.

## Seeks

```
at 0x100          # jump to absolute offset 0x100
at ofs_table      # jump to an offset previously read as `ofs_table`
at +padding       # advance `padding` bytes forward
```

`at +expr` is the variable-size cousin of `skip`.

## Loops

Fixed-count loop:

```
u32 count "Entry count"
loop count
  u32 entry "Entry"
end
```

`loop` caps at 10,000 iterations per site and `break` exits early.

Condition loop (for chunked containers, record streams, etc.):

```
while cursor < filesize
  u32 length "Length"
  str type 4 "Type"
  at +length
  if length == 0
    break
  end
end
```

`while` caps at 10,000 iterations and breaks automatically if the
cursor doesn't advance in an iteration.

## Conditionals

```
if version >= 2
  u32 flags hex "Flags"
else
  u16 small_flags "Flags"
end
```

### Operators

| Op | Meaning |
| --- | --- |
| `==` | equal |
| `!=` | not equal |
| `<` `<=` `>` `>=` | numeric comparison |
| `&` | true if `lhs AND rhs` is non-zero (bit test) |

String fields can't be compared yet — either read them as `x32` /
`x16` and compare the integer value (treating `"PK\x03\x04"` as the
number `0x04034B50`), or compare byte-by-byte with `u8` reads.

## Safety limits

To keep a bad template from locking the app:

- At most **100 000** fields emitted per parse.
- At most **10 000** iterations per `loop` or `while`.
- At most **32** levels of nested groups/loops/ifs.
- `while` breaks automatically if the cursor doesn't advance.
- Reads past end-of-file return zero and consume their nominal size.

Malformed templates are silently dropped at load time — fix the file
and reopen the Templates sheet.

## Example — a simple chunked format

```
name=My container
id=mycontainer
magic=4D 59 43 4E
le=true

group Header
  x32 magic   "Magic (MYCN)"
  u16 version "Version"
  u16 flags   "Flags"
  u32 entries "Number of chunks"
end

group Chunks
  loop entries
    group Chunk
      str  tag    4 "Tag"
      u32  length   "Length"
      if length & 0x80000000
        skip 0 "(continuation bit set)"
      end
      at +length
    end
  end
end
```
