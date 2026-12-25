package ru.finiki.launcher;

import javafx.scene.Group;
import javafx.scene.SceneAntialiasing;
import javafx.scene.SubScene;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.PerspectiveCamera;
import javafx.scene.paint.PhongMaterial;
import javafx.scene.shape.Box;
import javafx.scene.transform.Rotate;
import javafx.scene.AmbientLight;
import javafx.scene.PointLight;
import javafx.scene.image.Image;
import javafx.scene.image.PixelReader;

public final class SkinPreview3D extends StackPane {
    private final Group world = new Group();
    private final Group character = new Group();
    private final Rotate yaw = new Rotate(-18, Rotate.Y_AXIS);
    private final Rotate pitch = new Rotate(-5, Rotate.X_AXIS);
    private Image skin;
    private double dragX;
    private double dragY;

    public SkinPreview3D(double width, double height) {
        setPrefSize(width, height);
        setMinSize(74, 110);
        setStyle("-fx-background-color: #111a14; -fx-background-radius: 12px;");

        character.getTransforms().addAll(yaw, pitch);
        world.getChildren().add(character);

        AmbientLight ambient = new AmbientLight(Color.color(0.72, 0.78, 0.72));
        PointLight key = new PointLight(Color.color(1.0, 0.91, 0.72));
        key.setTranslateX(-230);
        key.setTranslateY(-260);
        key.setTranslateZ(-280);
        PointLight rim = new PointLight(Color.color(0.34, 0.72, 0.43));
        rim.setTranslateX(220);
        rim.setTranslateY(-80);
        rim.setTranslateZ(180);
        world.getChildren().addAll(ambient, key, rim);

        SubScene scene = new SubScene(world, width, height, true, SceneAntialiasing.BALANCED);
        scene.setFill(Color.web("#111a14"));
        PerspectiveCamera camera = new PerspectiveCamera(true);
        camera.setNearClip(0.1);
        camera.setFarClip(4000);
        camera.setFieldOfView(34);
        camera.setTranslateZ(-820);
        camera.setTranslateY(-6);
        scene.setCamera(camera);
        scene.widthProperty().bind(widthProperty());
        scene.heightProperty().bind(heightProperty());
        getChildren().add(scene);

        scene.addEventHandler(MouseEvent.MOUSE_PRESSED, event -> {
            dragX = event.getSceneX();
            dragY = event.getSceneY();
        });
        scene.addEventHandler(MouseEvent.MOUSE_DRAGGED, event -> {
            double dx = event.getSceneX() - dragX;
            double dy = event.getSceneY() - dragY;
            yaw.setAngle(yaw.getAngle() + dx * 0.65);
            pitch.setAngle(Math.max(-28, Math.min(28, pitch.getAngle() - dy * 0.35)));
            dragX = event.getSceneX();
            dragY = event.getSceneY();
        });
        scene.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2) {
                yaw.setAngle(-18);
                pitch.setAngle(-5);
            }
        });
        rebuildCharacter();
    }

    public void setSkin(Image skin) {
        this.skin = skin;
        rebuildCharacter();
    }

    private void rebuildCharacter() {
        Color skinTone = sample(8, 8, 8, 8, Color.web("#8b654c"));
        Color torsoTone = sample(20, 20, 8, 12, Color.web("#2e6a43"));
        Color armTone = sample(skin != null && skin.getHeight() == 64 ? 44 : 44, 20, 4, 12, torsoTone);
        Color leftArmTone = sample(skin != null && skin.getHeight() == 64 ? 36 : 44,
                skin != null && skin.getHeight() == 64 ? 52 : 20, 4, 12, armTone);
        Color legTone = sample(4, 20, 4, 12, Color.web("#253a2b"));
        Color leftLegTone = sample(skin != null && skin.getHeight() == 64 ? 20 : 4,
                skin != null && skin.getHeight() == 64 ? 52 : 20, 4, 12, legTone);

        Box head = part(82, 82, 82, 0, -132, 0, skinTone);
        Box torso = part(82, 118, 44, 0, -18, 0, torsoTone);
        Box rightArm = part(38, 118, 44, -62, -18, 0, armTone);
        Box leftArm = part(38, 118, 44, 62, -18, 0, leftArmTone);
        Box rightLeg = part(40, 116, 44, -21, 99, 0, legTone);
        Box leftLeg = part(40, 116, 44, 21, 99, 0, leftLegTone);

        character.getChildren().setAll(head, torso, rightArm, leftArm, rightLeg, leftLeg);
    }

    private Box part(double width, double height, double depth, double x, double y, double z, Color color) {
        Box box = new Box(width, height, depth);
        box.setTranslateX(x);
        box.setTranslateY(y);
        box.setTranslateZ(z);
        PhongMaterial material = new PhongMaterial(color);
        material.setSpecularColor(Color.color(0.52, 0.58, 0.52));
        material.setSpecularPower(24);
        box.setMaterial(material);
        return box;
    }

    private Color sample(int x, int y, int width, int height, Color fallback) {
        if (skin == null || skin.getPixelReader() == null) return fallback;
        PixelReader pixels = skin.getPixelReader();
        if (x + width > skin.getWidth() || y + height > skin.getHeight()) return fallback;
        double red = 0;
        double green = 0;
        double blue = 0;
        double opacity = 0;
        int count = 0;
        for (int py = y; py < y + height; py++) {
            for (int px = x; px < x + width; px++) {
                Color pixel = pixels.getColor(px, py);
                if (pixel.getOpacity() < 0.05) continue;
                red += pixel.getRed();
                green += pixel.getGreen();
                blue += pixel.getBlue();
                opacity += pixel.getOpacity();
                count++;
            }
        }
        if (count == 0) return fallback;
        return new Color(red / count, green / count, blue / count, opacity / count);
    }
}
