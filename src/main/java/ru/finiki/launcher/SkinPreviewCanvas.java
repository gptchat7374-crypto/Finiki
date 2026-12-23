package ru.finiki.launcher;

import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;

public final class SkinPreviewCanvas extends Canvas {
    private static final double BASE_WIDTH = 280;
    private static final double BASE_HEIGHT = 390;
    private Image skin;

    public SkinPreviewCanvas() {
        this(BASE_WIDTH, BASE_HEIGHT);
    }

    public SkinPreviewCanvas(double width, double height) {
        super(width, height);
        redraw();
    }

    public void setSkin(Image skin) {
        this.skin = skin;
        redraw();
    }

    private void redraw() {
        GraphicsContext graphics = getGraphicsContext2D();
        graphics.setImageSmoothing(false);
        graphics.setFill(Color.web("#17191d"));
        graphics.fillRoundRect(0, 0, getWidth(), getHeight(), 18, 18);
        graphics.setStroke(Color.web("#343941"));
        graphics.setLineWidth(1.2);
        graphics.strokeRoundRect(0.6, 0.6, getWidth() - 1.2, getHeight() - 1.2, 18, 18);

        graphics.save();
        graphics.scale(getWidth() / BASE_WIDTH, getHeight() / BASE_HEIGHT);
        if (skin == null || skin.getWidth() != 64 || (skin.getHeight() != 64 && skin.getHeight() != 32)) {
            drawPlaceholder(graphics);
        } else {
            drawSkin(graphics);
        }
        graphics.restore();
    }

    private void drawSkin(GraphicsContext graphics) {
        boolean modern = skin.getHeight() == 64;
        drawPart(graphics, 8, 8, 8, 8, 92, 18, 96, 96);
        if (modern) drawPart(graphics, 40, 8, 8, 8, 92, 18, 96, 96);

        drawPart(graphics, 20, 20, 8, 12, 92, 124, 96, 144);
        if (modern) drawPart(graphics, 20, 36, 8, 12, 92, 124, 96, 144);

        drawPart(graphics, 44, 20, 4, 12, 44, 124, 48, 144);
        drawPart(graphics, modern ? 36 : 44, modern ? 52 : 20, 4, 12, 188, 124, 48, 144);
        if (modern) {
            drawPart(graphics, 44, 36, 4, 12, 44, 124, 48, 144);
            drawPart(graphics, 52, 52, 4, 12, 188, 124, 48, 144);
        }

        drawPart(graphics, 4, 20, 4, 12, 92, 273, 48, 112);
        drawPart(graphics, modern ? 20 : 4, modern ? 52 : 20, 4, 12, 140, 273, 48, 112);
        if (modern) {
            drawPart(graphics, 4, 36, 4, 12, 92, 273, 48, 112);
            drawPart(graphics, 4, 52, 4, 12, 140, 273, 48, 112);
        }
    }

    private void drawPart(GraphicsContext graphics, int sourceX, int sourceY, int sourceWidth, int sourceHeight,
                          double targetX, double targetY, double targetWidth, double targetHeight) {
        if (sourceX + sourceWidth > skin.getWidth() || sourceY + sourceHeight > skin.getHeight()) return;
        graphics.drawImage(skin, sourceX, sourceY, sourceWidth, sourceHeight,
                targetX, targetY, targetWidth, targetHeight);
    }

    private void drawPlaceholder(GraphicsContext graphics) {
        graphics.setFill(Color.web("#76543d"));
        graphics.fillRect(92, 18, 96, 96);
        graphics.setFill(Color.web("#35271f"));
        graphics.fillRect(92, 18, 96, 24);
        graphics.setFill(Color.web("#e8c19a"));
        graphics.fillRect(108, 58, 12, 12);
        graphics.fillRect(160, 58, 12, 12);
        graphics.setFill(Color.web("#34251e"));
        graphics.fillRect(132, 78, 20, 8);
        graphics.setFill(Color.web("#2e6a43"));
        graphics.fillRect(92, 124, 96, 144);
        graphics.fillRect(44, 124, 48, 144);
        graphics.fillRect(188, 124, 48, 144);
        graphics.setFill(Color.web("#253a2b"));
        graphics.fillRect(92, 273, 48, 112);
        graphics.fillRect(140, 273, 48, 112);
    }
}
