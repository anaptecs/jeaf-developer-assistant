# Live Markdown for Eclipse

This text is **bold**, *italic* or **bold with *italic* inside**. Code like `getMarkdown()` uses the font of the editor, and links such as [the concept](https://example.com/concept) hide their address. Move the cursor into one of them, and the Markdown characters appear.

## Lists

- First entry with a longer text, so that the line wraps and the second line starts below the text and not below the bullet. Make the window smaller to see it.
- Second entry
  - Nested entry with **bold** text
  - Another one
    1. Numbered
    2. Still numbered
- Last entry

### Tasks

- [x] Hide the Markdown characters
- [x] Show a table and an image
- [ ] Click a box to change it

## Quote and code

> Lines of a quote have a bar in front of them.
> The second line also contains `code`.

```java
/** The marks around the code are hidden. */
@Override
public String getName( ) {
  return name == null ? "" : name.trim();  // Click here to select the language
}
```

```xml
<dependency scope="test">
  <!-- Other languages have their own colors -->
  <version>1.0</version>
</dependency>
```

```sql
SELECT name, COUNT(*) FROM person WHERE age > 18 GROUP BY name -- Adults
```

## Table

| Mode | What the user sees | Editing |
| --- | --- | :-: |
| Display | Formatted text without **Markdown characters** | No |
| Live editing | Formatted text, the Markdown characters only appear where the cursor is | Yes |
| Source | Markdown with all characters, like `**bold**` | Yes |

Click into a cell to edit it.

## Image

![Two boxes](sample.png)

---

The end. Special characters such as \*stars\* are shown without the backslash.

~~Old text~~ with <b>tags</b> &amp; https://example.com/page.

<details><summary>Changes</summary>

- Hidden entry

</details>
