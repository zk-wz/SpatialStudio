import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Generate small previews without changing the original upload files. */
class EnvironmentSampleThumbnails {
    public static void main(String[] args) throws Exception {
        Path output = Path.of("SpatialStudio/app/src/main/assets/environment-thumbnails");
        Files.createDirectories(output);
        for (String file : args) {
            Path source = Path.of(file);
            BufferedImage image = ImageIO.read(source.toFile());
            int width = 512;
            int height = Math.round((float) width * image.getHeight() / image.getWidth());
            BufferedImage preview = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            var graphics = preview.createGraphics();
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.drawImage(image, 0, 0, width, height, null);
            graphics.dispose();
            String name = source.getFileName().toString();
            ImageIO.write(preview, "jpg", output.resolve(name.substring(0, name.lastIndexOf('.')) + ".jpg").toFile());
        }
    }
}
