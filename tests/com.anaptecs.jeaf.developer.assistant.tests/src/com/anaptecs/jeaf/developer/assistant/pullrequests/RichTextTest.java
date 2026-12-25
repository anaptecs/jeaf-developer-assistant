package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;

import org.junit.jupiter.api.Test;

class RichTextTest {
  private static final String COMMIT = "0123456789abcdef0123456789abcdef01234567";

  @Test
  void references( ) {
    assertEquals(Map.of("@jane", "https://github.com/jane", "#12", "https://github.com/a/b/issues/12?x=1&y=2", "0123456",
        "https://github.com/a/b/commit/" + COMMIT, COMMIT, "https://github.com/a/b/commit/" + COMMIT),
        new RichText("", "<p><a class=\"user-mention notranslate\" href=\"https://github.com/jane\">@jane</a>"
            + " <a class=\"issue-link js-issue-link\" data-id=\"1\" href=\"https://github.com/a/b/issues/12?x=1&amp;y=2\">#12</a>"
            + " <a class=\"commit-link\" href=\"https://github.com/a/b/commit/" + COMMIT + "\"><tt>0123456</tt></a>"
            + " <a href=\"https://example.org\">normal link</a></p>").references());
    assertEquals(Map.of(), RichText.EMPTY.references());
  }

  @Test
  void privatePictures( ) {
    String id = "01234567-89ab-cdef-0123-456789abcdef";
    String address = "https://private-user-images.githubusercontent.com/1/2-" + id + ".png?jwt=a&b";
    RichText text = new RichText("", "<a href=\"x\"><img alt=\"\" src=\"" + address.replace("&", "&amp;") + "\"></a>");
    assertEquals(address, text.pictureAddress("https://github.com/user-attachments/assets/" + id));
    String other = "https://github.com/user-attachments/assets/" + id.replace('0', '1');
    assertEquals(other, text.pictureAddress(other));
    assertEquals("https://example.org/a.png", text.pictureAddress("https://example.org/a.png"));
  }
}
