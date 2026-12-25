package org.trostheide.gantry.svgtoolbox.processors;

import org.apache.batik.parser.AWTTransformProducer;
import org.apache.batik.parser.TransformListParser;
import org.trostheide.gantry.svgtoolbox.Config;
import org.trostheide.gantry.svgtoolbox.HatchStyle;
import org.trostheide.gantry.svgtoolbox.Processor;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.awt.*;
import java.awt.geom.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class HatchProcessor implements Processor {
    private final java.util.function.Function<Document,AffineTransform> physicalTransform;
    public HatchProcessor(){this(null);}
    public HatchProcessor(java.util.function.Function<Document,AffineTransform> transform){physicalTransform=transform;}
    private AffineTransform physical;


    private static final String SVG_NS = "http://www.w3.org/2000/svg";

    @Override
    public void process(Document doc, Config config) {
        physical=physicalTransform==null?new AffineTransform():physicalTransform.apply(doc);
        if (!config.enableHatching())
            return;

        NodeList elements = doc.getElementsByTagName("*");
        List<Element> shapesToHatch = new ArrayList<>();

        // 1. Identify candidates
        for (int i = 0; i < elements.getLength(); i++) {
            Element el = (Element) elements.item(i);
            String fill = el.getAttribute("fill");

            if (fill == null || fill.isEmpty() || "none".equalsIgnoreCase(fill))
                continue;
            if (shouldSkipColor(fill, config))
                continue;

            shapesToHatch.add(el);
        }

        // 2. Process
        int count = 0;
        for (Element el : shapesToHatch) {
            try {
                if (hatchShape(doc, el, config)) {
                    count++;
                }
            } catch (Exception e) {
                if(e instanceof java.util.concurrent.CancellationException)throw (java.util.concurrent.CancellationException)e;
                if(config.globalStyle().penFill()!=null || config.overrides().values().stream().anyMatch(h->h.penFill()!=null))throw new IllegalArgumentException("Fill failed: "+e.getMessage(),e);
                System.err.println("Skipped shape due to error: " + e.getMessage());
            }
        }
        java.util.logging.Logger.getLogger("gantry.svgtoolbox").fine("Baked geometry for " + count + " shapes.");
    }

    private boolean shouldSkipColor(String hex, Config config) {
        if (config.noHatchColors().isEmpty())
            return false;
        try {
            Color c = Color.decode(hex);
            for (Color skip : config.noHatchColors()) {
                if (c.equals(skip))
                    return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private boolean hatchShape(Document doc, Element target, Config config) {
        String color = target.getAttribute("fill");
        HatchStyle style = getStyleFor(color, config);
        String patternName = style.patternName().toLowerCase();

        // If the pattern is exactly "none", we do not create hatches and we
        // preserve the original element exactly as-is (do not remove fill).
        if ("none".equals(patternName)) {
            return false;
        }

        // A. Get Local Geometry
        Shape localShape = org.trostheide.gantry.svgtoolbox.core.ShapeParser.parse(target);
        if (localShape == null)
            return false;

        // B. Calculate World Transform (Cumulative up to root)
        AffineTransform globalTransform = getGlobalTransform(target);

        // C. Convert Shape to World Space
        Shape worldShape = globalTransform.createTransformedShape(localShape);

        // D. Check Area Filter (in World Space pixels)
        Rectangle2D bounds = worldShape.getBounds2D();
        if (style.penFill()==null && (bounds.getWidth() * bounds.getHeight()) < config.minHatchArea()) {
            return false;
        }

        Element group = doc.createElementNS(SVG_NS, "g");
        group.setAttribute("stroke", color);

        double finalStrokeWidth = config.strokeWidth() > 0 ? config.strokeWidth() : 1.0;
        group.setAttribute("stroke-width", String.format(Locale.US, "%.2f", finalStrokeWidth));
        group.setAttribute("fill", "none");

        // "empty" logic: we just apply the outline, no hatches.
        if ("empty".equals(patternName)) {
            // We can just append the equivalent outline path
            Element outline = doc.createElementNS(SVG_NS, "path");
            outline.setAttribute("d", getPathData(worldShape));
            outline.setAttribute("fill", "none");
            outline.setAttribute("stroke", color);
            outline.setAttribute("stroke-width", String.format(Locale.US, "%.2f", finalStrokeWidth));
            
            group.appendChild(outline);
            doc.getDocumentElement().appendChild(group);
            target.getParentNode().removeChild(target);
            return true;
        }

        // E. Generate Lines (Delegated to Strategy)
        org.trostheide.gantry.svgtoolbox.patterns.HatchPattern pattern;

        switch (patternName) {
            case "cross":
                pattern = new org.trostheide.gantry.svgtoolbox.patterns.CrossHatchPattern();
                break;
            case "zigzag":
                pattern = new org.trostheide.gantry.svgtoolbox.patterns.ZigZagHatchPattern();
                break;
            case "wave":
                pattern = new org.trostheide.gantry.svgtoolbox.patterns.WaveHatchPattern();
                break;
            case "dot":
                 pattern = new org.trostheide.gantry.svgtoolbox.patterns.DotHatchPattern();
                 break;
            case "linear":
            default:
                pattern = new org.trostheide.gantry.svgtoolbox.patterns.LinearHatchPattern();
                break;
        }

        List<Shape> hatchShapes;
        if(style.penFill()!=null) {
            if(!"linear".equals(patternName))throw new IllegalArgumentException("Pen-width fill requires straight lines.");
            Shape targetMm=physical.createTransformedShape(worldShape);
            List<Shape> physicalPaths;
            @SuppressWarnings("unchecked") var previews=(java.util.List<org.trostheide.gantry.svgtoolbox.patterns.PenFillGeometry.Result>)doc.getUserData("gantry.fillPreviews");
            if(previews!=null){var preview=org.trostheide.gantry.svgtoolbox.patterns.PenFillGeometry.preview(targetMm,style.angle(),style.penFill());if(previews.size()>=1000 || previews.stream().mapToInt(p->p.paths().size()).sum()+preview.paths().size()>3000)throw new IllegalArgumentException("Coverage preview is too complex. Preview fewer areas or reduce overlap.");previews.add(preview);physicalPaths=preview.paths();}
            else physicalPaths=org.trostheide.gantry.svgtoolbox.patterns.PenFillGeometry.paths(targetMm,style.angle(),style.penFill());
            try {
                AffineTransform inverse=physical.createInverse();
                hatchShapes=physicalPaths.stream().map(inverse::createTransformedShape).toList();
            }catch(java.awt.geom.NoninvertibleTransformException ex){throw new IllegalArgumentException("Invalid fill scale",ex);}
        }else hatchShapes = pattern.generate(worldShape, config, style);

        // Optional: append original outline so it has bounds? Some plotters like outline + fill.
        // Let's add the outline path as well to "close" the hatch visually.
        Element outline = doc.createElementNS(SVG_NS, "path");
        outline.setAttribute("d", getPathData(worldShape));
        outline.setAttribute("fill", "none");
        if(style.penFill()==null)group.appendChild(outline);

        // F. Serialize lines
        for (Shape s : hatchShapes) {
            if (s instanceof Line2D) {
                Line2D l = (Line2D) s;
                Element line = doc.createElementNS(SVG_NS, "line");
                line.setAttribute("x1", String.format(Locale.US, "%.4f", l.getX1()));
                line.setAttribute("y1", String.format(Locale.US, "%.4f", l.getY1()));
                line.setAttribute("x2", String.format(Locale.US, "%.4f", l.getX2()));
                line.setAttribute("y2", String.format(Locale.US, "%.4f", l.getY2()));
                group.appendChild(line);
            } else if (s instanceof org.apache.batik.ext.awt.geom.ExtendedGeneralPath
                    || s instanceof java.awt.geom.Path2D) {
                
                Element path = doc.createElementNS(SVG_NS, "path");
                path.setAttribute("d", style.penFill()==null?getPathData(s):physicalLineData(s));
                path.setAttribute("fill", "none");
                group.appendChild(path);
            } else if (s instanceof java.awt.geom.Ellipse2D) {
                // Serialize Dots
                java.awt.geom.Ellipse2D e = (java.awt.geom.Ellipse2D) s;
                Element circle = doc.createElementNS(SVG_NS, "circle");
                circle.setAttribute("cx", String.format(Locale.US, "%.4f", e.getCenterX()));
                circle.setAttribute("cy", String.format(Locale.US, "%.4f", e.getCenterY()));
                circle.setAttribute("r", String.format(Locale.US, "%.4f", e.getWidth() / 2.0));
                circle.setAttribute("fill", color);
                circle.setAttribute("stroke", "none");
                group.appendChild(circle);
            }
        }

        // G. Replace Original
        doc.getDocumentElement().appendChild(group);
        target.getParentNode().removeChild(target);

        return true;
    }

    /** Avoid rounding small SVG units before their physical scale is applied. */
    private String physicalLineData(Shape shape) {
        var iterator=shape.getPathIterator(null);double[] point=new double[6];StringBuilder data=new StringBuilder();
        while(!iterator.isDone()) {
            int type=iterator.currentSegment(point);
            if(type==java.awt.geom.PathIterator.SEG_MOVETO || type==java.awt.geom.PathIterator.SEG_LINETO)
                data.append(type==java.awt.geom.PathIterator.SEG_MOVETO?'M':'L').append(point[0]).append(',').append(point[1]).append(' ');
            else if(type==java.awt.geom.PathIterator.SEG_CLOSE)data.append("Z ");
            else throw new IllegalArgumentException("Expected straight pen-fill paths");
            iterator.next();
        }
        return data.toString();
    }

    private String getPathData(Shape s) {
        java.awt.geom.PathIterator pi = s.getPathIterator(null);
        StringBuilder d = new StringBuilder();
        double[] c = new double[6];
        while (!pi.isDone()) {
            int type = pi.currentSegment(c);
            switch (type) {
                case java.awt.geom.PathIterator.SEG_MOVETO:
                    d.append(String.format(Locale.US, "M%.4f,%.4f ", c[0], c[1]));
                    break;
                case java.awt.geom.PathIterator.SEG_LINETO:
                    d.append(String.format(Locale.US, "L%.4f,%.4f ", c[0], c[1]));
                    break;
                case java.awt.geom.PathIterator.SEG_QUADTO:
                    d.append(String.format(Locale.US, "Q%.4f,%.4f %.4f,%.4f ", c[0], c[1], c[2], c[3]));
                    break;
                case java.awt.geom.PathIterator.SEG_CUBICTO:
                    d.append(String.format(Locale.US, "C%.4f,%.4f %.4f,%.4f %.4f,%.4f ", c[0], c[1], c[2], c[3], c[4], c[5]));
                    break;
                case java.awt.geom.PathIterator.SEG_CLOSE:
                    d.append("Z ");
                    break;
            }
            pi.next();
        }
        return d.toString().trim();
    }

    // --- Transform Logic ---

    private AffineTransform getGlobalTransform(Element el) {
        AffineTransform at = new AffineTransform();
        List<Element> ancestors = new ArrayList<>();

        Node current = el;
        while (current instanceof Element && !"svg".equals(current.getNodeName())) {
            ancestors.add((Element) current);
            current = current.getParentNode();
        }
        Collections.reverse(ancestors); // Root -> Leaf

        for (Element e : ancestors) {
            if (e.hasAttribute("transform")) {
                AffineTransform t = parseTransform(e.getAttribute("transform"));
                if (t != null)
                    at.concatenate(t);
            }
        }
        return at;
    }

    private AffineTransform parseTransform(String val) {
        try {
            AWTTransformProducer producer = new AWTTransformProducer();
            TransformListParser parser = new TransformListParser();
            parser.setTransformListHandler(producer);
            parser.parse(val);
            return producer.getAffineTransform();
        } catch (Exception e) {
            return null;
        }
    }

    private HatchStyle getStyleFor(String hex, Config config) {
        if (hex != null && config.overrides().containsKey(hex.toLowerCase())) {
            return config.overrides().get(hex.toLowerCase());
        }
        return config.globalStyle();
    }

}