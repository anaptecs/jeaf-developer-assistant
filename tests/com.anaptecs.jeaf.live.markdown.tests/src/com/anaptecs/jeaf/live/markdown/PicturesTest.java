package com.anaptecs.jeaf.live.markdown;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.ImageLoader;
import org.eclipse.swt.graphics.PaletteData;
import org.eclipse.swt.widgets.Display;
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

  private static byte[] createPicture( ) {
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
