package com.anaptecs.jeaf.live.markdown;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.ImageLoader;
import org.eclipse.swt.graphics.PaletteData;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.sun.net.httpserver.HttpServer;

class PicturesTest {
  private static final int HEIGHT = 120;

  private HttpServer server;

  private String address;

  @BeforeEach
  void startServer( ) throws Exception {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    address = "http://127.0.0.1:" + server.getAddress().getPort();
    byte[] picture = createPicture();
    server.createContext("/picture.png", exchange -> {
      exchange.sendResponseHeaders(200, picture.length);
      exchange.getResponseBody().write(picture);
      exchange.close();
    });
    server.createContext("/moved.png", exchange -> {
      exchange.getResponseHeaders().add("Location", "/picture.png");
      exchange.sendResponseHeaders(302, -1);
      exchange.close();
    });
    server.createContext("/text.png", exchange -> {
      exchange.sendResponseHeaders(200, 4);
      exchange.getResponseBody().write("Text".getBytes());
      exchange.close();
    });
    server.start();
  }

  @AfterEach
  void stopServer( ) {
    server.stop(0);
  }

  static byte[] createPicture( ) {
    ImageLoader loader = new ImageLoader();
    loader.data = new ImageData[] { new ImageData(200, HEIGHT, 24, new PaletteData(0xFF0000, 0xFF00, 0xFF)) };
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    loader.save(output, SWT.IMAGE_PNG);
    return output.toByteArray();
  }

  @Test
  void loadsPicturesFromTheWeb( ) {
    UI.run(MarkdownMode.DISPLAY, SWT.NONE, text -> {
      text.setMarkdown("![Picture](" + address + "/picture.png)");
      assertTrue(text.computeSize(500, SWT.DEFAULT).y < HEIGHT);
      UI.waitFor("picture", ( ) -> text.computeSize(500, SWT.DEFAULT).y >= HEIGHT);
      text.setMarkdown("![Moved](" + address + "/moved.png)");
      UI.waitFor("moved picture", ( ) -> text.computeSize(500, SWT.DEFAULT).y >= HEIGHT);
      int height = text.computeSize(500, SWT.DEFAULT).y;
      text.setMarkdown("<img src=\"" + address + "/picture.png\" width=\"100\">");
      assertEquals(height - HEIGHT / 2, text.computeSize(500, SWT.DEFAULT).y);
    });
  }

  @Test
  void loadsPicturesFromOtherAddresses( ) {
    UI.run(MarkdownMode.DISPLAY, SWT.NONE, text -> {
      text.setPictureResolver(path -> path.replace("https://example.org", address));
      text.setMarkdown("![Picture](https://example.org/picture.png)");
      UI.waitFor("picture", ( ) -> text.computeSize(500, SWT.DEFAULT).y >= HEIGHT);
      assertEquals("![Picture](https://example.org/picture.png)", text.getMarkdown());
    });
  }

  @Test
  void loadsPicturesFromTheFolder( @TempDir Path folder ) throws Exception {
    Files.write(folder.resolve("picture.png"), createPicture());
    Path subfolder = Files.createDirectory(folder.resolve("texts"));
    UI.run(MarkdownMode.DISPLAY, SWT.NONE, text -> {
      text.setMarkdown("![Picture](picture.png)");
      text.setBaseFolder(folder);
      UI.waitFor("picture", ( ) -> text.computeSize(500, SWT.DEFAULT).y >= HEIGHT);
    });
    assertEquals("Not supported: ../picture.png", findProblem("../picture.png", subfolder));
  }

  private static Shell[] windows( MarkdownText text ) {
    return text.getShell().getShells();
  }

  private static void pressMouse( Control control, int x, int y ) {
    for (int type : new int[] { SWT.MouseDown, SWT.MouseUp }) {
      Event event = new Event();
      event.button = 1;
      event.count = 1;
      event.stateMask = type == SWT.MouseUp ? SWT.BUTTON1 : 0;
      event.x = x;
      event.y = y;
      if (!control.isDisposed()) {
        control.notifyListeners(type, event);
      }
    }
  }

  /**
   * Only one window for each text, as Linux may report the focus of a closed window late.
   */
  private void enlarge( MarkdownMode mode, Consumer<Shell> close ) {
    UI.run(mode, text -> {
      text.setMarkdown("First\n\n![Picture](" + address + "/picture.png)");
      UI.waitFor("picture", ( ) -> text.getLinePixel(3) - text.getLinePixel(2) >= HEIGHT);
      Point position = text.getLocationAtOffset(text.getOffsetAtLine(2));
      pressMouse(text, position.x + 20, position.y + 20);
      assertEquals(0, text.getSourceCaret());
      UI.waitFor("window", ( ) -> windows(text).length == 1);
      Shell window = windows(text)[0];
      assertEquals(new Point(3 * 200 + 2, 3 * HEIGHT + 2), window.getSize());
      close.accept(window);
      assertTrue(window.isDisposed());

      text.setPictureZoom(false);
      assertFalse(text.click(position.x + 20, position.y + 20, 0));
    });
  }

  @Test
  void clickEnlargesPicture( ) {
    enlarge(MarkdownMode.DISPLAY, window -> {
      // Second click of a double-click
      Event event = new Event();
      event.count = 2;
      window.notifyListeners(SWT.MouseDown, event);
      assertFalse(window.isDisposed());
      pressMouse(window, 5, 5);
    });
    enlarge(MarkdownMode.LIVE, window -> {
      Event event = new Event();
      event.character = SWT.ESC;
      window.notifyListeners(SWT.KeyDown, event);
    });
  }

  @Test
  void enlargedPictureFitsIntoWindow( ) {
    Rectangle screen = new Rectangle(0, 20, 2000, 1200);
    Rectangle window = new Rectangle(100, 100, 1000, 800);
    // Small pictures are not enlarged without limit
    assertEquals(new Rectangle(569, 484, 62, 32), PictureWindow.place(new Rectangle(0, 0, 20, 10), window, screen));
    assertEquals(new Rectangle(149, 274, 902, 452), PictureWindow.place(new Rectangle(0, 0, 600, 300), window, screen));
    assertEquals(new Rectangle(149, 274, 902, 452), PictureWindow.place(new Rectangle(0, 0, 3000, 1500), window, screen));
    // Window is partly outside of the screen
    assertEquals(new Rectangle(1098, 274, 902, 452), PictureWindow.place(new Rectangle(0, 0, 600, 300),
        new Rectangle(1500, 100, 1000, 800), screen));
  }

  @Test
  void reportsProblems( ) {
    assertEquals("Server answered with HTTP 404.", findProblem(address + "/missing.png", null));
    assertEquals("Format of the picture is not supported.", findProblem(address + "/text.png", null));
    assertEquals("Not supported: file:/picture.png", findProblem("file:/picture.png", null));
  }

  private static String findProblem( String path, Path folder ) {
    String[] problem = new String[1];
    UI.run(MarkdownMode.DISPLAY, text -> {
      Pictures pictures = new Pictures(Display.getCurrent(), ( ) -> {
      });
      pictures.setFolder(folder, folder);
      pictures.get(path);
      UI.waitFor("problem", ( ) -> pictures.getProblem(path) != null);
      problem[0] = pictures.getProblem(path);
      pictures.dispose();
    });
    return problem[0];
  }
}
