package org.trostheide.gantry.app.gui;

import java.awt.Component;
import javax.swing.*;
import org.trostheide.gantry.app.session.DocumentSession;
import org.trostheide.gantry.app.session.PenLibrary;

final class ManagePensDialog {
    private ManagePensDialog() {}

    static void show(Component parent, DocumentSession documentSession, Runnable changed) {
        String[] actions = {"Edit pen", "Add pen", "Assign layers", "Done"};
        while (true) {
            int action = JOptionPane.showOptionDialog(parent,
                    "Name physical pens, set their preview colour and nib width, and assign them to artwork layers.",
                    "Manage Pens", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE,
                    null, actions, actions[0]);
            if (action < 0 || action == 3) return;
            try {
                PenLibrary library = documentSession.penLibrary();
                if (action == 0 || action == 1) {
                    PenLibrary.Pen old = null;
                    if (action == 0) {
                        Object choice = JOptionPane.showInputDialog(parent, "Choose a pen to edit:", "Edit pen",
                                JOptionPane.PLAIN_MESSAGE, null, library.pens().stream()
                                        .map(p -> p.id() + " · " + p.name()).toArray(), null);
                        if (choice == null) continue;
                        String id = choice.toString().split(" · ", 2)[0];
                        old = library.pens().stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
                    }
                    JTextField name = new JTextField(old == null ? "" : old.name(), 22);
                    JTextField color = new JTextField(old == null || old.color() == null ? "" : old.color(), 10);
                    JTextField width = new JTextField(old == null ? "0.3" : Double.toString(old.widthMm()), 8);
                    JPanel fields = new JPanel(new java.awt.GridLayout(3, 2, 8, 8));
                    fields.add(new JLabel("Name")); fields.add(name);
                    fields.add(new JLabel("Preview colour (#RRGGBB, optional)")); fields.add(color);
                    fields.add(new JLabel("Nib width (mm)")); fields.add(width);
                    if (JOptionPane.showConfirmDialog(parent, fields, action == 0 ? "Edit pen" : "Add pen",
                            JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) continue;
                    String hex = color.getText().trim();
                    if (!hex.isEmpty() && !hex.matches("#[0-9a-fA-F]{6}"))
                        throw new IllegalArgumentException("Colour must be #RRGGBB or empty.");
                    double widthMm = Double.parseDouble(width.getText().trim());
                    if (!Double.isFinite(widthMm) || widthMm <= 0)
                        throw new IllegalArgumentException("Nib width must be a positive number.");
                    if (action == 0) documentSession.editPen(new PenLibrary.Pen(old.id(), name.getText(), hex, widthMm));
                    else documentSession.addPen(name.getText(), hex, widthMm);
                } else {
                    JList<String> layers = new JList<>(java.util.stream.IntStream.range(0,
                            documentSession.currentOutput().layers().size())
                            .mapToObj(i -> (i + 1) + " · " + documentSession.currentOutput().layers().get(i).id())
                            .toArray(String[]::new));
                    layers.setVisibleRowCount(Math.min(8, layers.getModel().getSize()));
                    layers.setSelectedIndex(0);
                    layers.getAccessibleContext().setAccessibleName("Artwork layers");
                    JComboBox<String> pens = new JComboBox<>(library.pens().stream()
                            .map(p -> p.name() + " · " + p.widthMm() + " mm · " + p.id()).toArray(String[]::new));
                    Object[] fields = {"Choose layers (Ctrl/Cmd-click or Shift-click for several):",
                            new JScrollPane(layers), "Assign physical pen:", pens};
                    if (JOptionPane.showConfirmDialog(parent, fields, "Assign pen to layers",
                            JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION
                            || layers.isSelectionEmpty() || pens.getSelectedIndex() < 0) continue;
                    documentSession.assignPen(java.util.Arrays.stream(layers.getSelectedIndices()).boxed().toList(),
                            library.pens().get(pens.getSelectedIndex()).id());
                }
                changed.run();
            } catch (IllegalArgumentException ex) {
                JOptionPane.showMessageDialog(parent, ex.getMessage(), "Invalid pen", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

}
