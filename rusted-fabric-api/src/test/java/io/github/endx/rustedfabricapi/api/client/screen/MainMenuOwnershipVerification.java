package io.github.endx.rustedfabricapi.api.client.screen;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import com.Element;
import com.ElementDocument;
import io.github.endx.rustedfabricapi.api.event.RustedFabricEvent;
import io.github.endx.rustedfabricapi.api.util.Identifier;
import io.github.endx.rustedfabricapi.internal.client.screen.MainMenuRuntime;

/** Exercises native-style reference ownership without loading the LibRocket native library. */
final class MainMenuOwnershipVerification {
    private MainMenuOwnershipVerification() { }

    static void verify() {
        verifySuccessfulDecoration(true, true);
        verifySuccessfulDecoration(true, false);
        verifySuccessfulDecoration(false, false);
        verifyFailedDecoration("label");
        verifyFailedDecoration("button");
        verifyFailedDecoration("spacer");
        verifyFailedDecoration("spacer-style");
    }

    private static void verifySuccessfulDecoration(boolean spacer, boolean trailingButton) {
        Fixture fixture = new Fixture(spacer, trailingButton);
        try (RustedFabricEvent.Registration ignored = register(() -> "Java Mods")) {
            MainMenuRuntime.decorate(fixture.document);
            require(fixture.clones.size() == (spacer ? 2 : 1), "wrong clone count");
            Node button = fixture.clones.get(0);
            require("__rustedfabricapi_main_menu_action__contract:ownership".equals(
                            button.attributes.get("onclick")), "clone lost its click action");
            require("Java Mods".equals(button.children.get(0).text), "clone lost its label");
            require(fixture.panel.children.indexOf(button) == (spacer ? 2 : 1),
                    "clone changed native button order");
            if (spacer) {
                require("spacer-style".equals(fixture.clones.get(1).classes),
                        "spacer lost the native template class");
            }
            for (Node clone : fixture.clones) {
                require(clone.references == 1 && clone.releaseCalls == 1,
                        "attached clone must retain only its parent's reference");
            }
            MainMenuRuntime.decorate(fixture.document);
            require(fixture.clones.size() == (spacer ? 2 : 1),
                    "decorating the same document twice duplicated clones");
            fixture.verifyOriginalsUntouched();
            fixture.disposeAndVerify();
        }
    }

    private static void verifyFailedDecoration(String stage) {
        Fixture fixture = new Fixture(true, true);
        fixture.failInsertionTag = stage;
        fixture.failSpacerStyle = "spacer-style".equals(stage);
        AtomicInteger labels = new AtomicInteger();
        try (RustedFabricEvent.Registration ignored = register(() -> {
            if (labels.incrementAndGet() > 1 && "label".equals(stage)) throw fixture.failure;
            return "Java Mods";
        })) {
            try {
                MainMenuRuntime.decorate(fixture.document);
                throw new AssertionError("expected failure at " + stage);
            } catch (RuntimeException failure) {
                require(failure == fixture.failure, "decoration hid the original failure");
            }
            require(fixture.clones.size() == (stage.startsWith("spacer") ? 2 : 1),
                    "unexpected clones after failed decoration");
            for (Node clone : fixture.clones) {
                boolean attached = fixture.panel.children.contains(clone);
                require(clone.releaseCalls == 1 && clone.references == (attached ? 1 : 0),
                        "failed decoration did not release exactly the clone-owned reference");
            }
            fixture.verifyOriginalsUntouched();
            fixture.disposeAndVerify();
        }
    }

    private static RustedFabricEvent.Registration register(Supplier<String> label) {
        return MainMenuRuntime.register(MainMenuButton.dynamic(
                Identifier.of("contract", "ownership"), label, () -> { }));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class Fixture {
        final List<Node> clones = new ArrayList<Node>();
        final RuntimeException failure = new IllegalStateException("native decoration failure");
        final Node document = new Node(this, "document", null);
        final Node panel = new Node(this, "panel", null);
        final List<Node> originals = new ArrayList<Node>();
        String failInsertionTag;
        boolean failSpacerStyle;

        Fixture(boolean spacer, boolean trailingButton) {
            document.documentPath = "gui/mainMenu.rml";
            document.children.add(panel);
            Node button = new Node(this, "button", "modsButton");
            button.children.add(new Node(this, "p", null));
            panel.children.add(button);
            if (spacer) {
                Node space = new Node(this, "spacer", null);
                space.classes = "spacer-style";
                panel.children.add(space);
            }
            if (trailingButton) panel.children.add(new Node(this, "button", "nextButton"));
            collectOriginals(document);
        }

        private void collectOriginals(Node node) {
            originals.add(node);
            for (Node child : node.children) collectOriginals(child);
        }

        void verifyOriginalsUntouched() {
            for (Node original : originals) {
                require(original.releaseCalls == 0 && original.references == 1,
                        "decoration released a borrowed document/template element");
            }
        }

        void disposeAndVerify() {
            document.releaseOwnedReference();
            for (Node clone : clones) {
                require(clone.references == 0, "clone survived destruction of its document");
            }
        }
    }

    /** Clones start owned by their caller; insertion acquires an independent parent reference. */
    private static final class Node extends ElementDocument {
        final Fixture fixture;
        final String tag;
        final Map<String, String> attributes = new LinkedHashMap<String, String>();
        final List<Node> children = new ArrayList<Node>();
        String classes = "";
        String text = "";
        int references = 1;
        int releaseCalls;

        Node(Fixture fixture, String tag, String id) {
            this.fixture = fixture;
            this.tag = tag;
            if (id != null) attributes.put("id", id);
        }

        @Override public boolean equals(Object other) { return this == other; }
        @Override public int hashCode() { return System.identityHashCode(this); }
        @Override public int getNumChildren() { return children.size(); }
        @Override public Element getChild(int index) { return children.get(index); }
        @Override public String getTagName() { return tag; }
        @Override public String getClassNames() { return classes; }
        @Override public void setAttribute(String name, String value) { attributes.put(name, value); }
        @Override public void setTextNoCharset(String value, boolean newlines) { text = value; }
        @Override public boolean loadCharsetIfNeededWithCurrentText() { return false; }

        @Override public Element getElementById(String id) {
            if (id.equals(attributes.get("id"))) return this;
            for (Node child : children) {
                Element found = child.getElementById(id);
                if (found != null) return found;
            }
            return null;
        }

        @Override public void setClassNames(String value) {
            if (fixture.failSpacerStyle && "spacer".equals(tag)) throw fixture.failure;
            classes = value;
        }

        @Override public Element clone() {
            Node copy = copyTree();
            fixture.clones.add(copy);
            return copy;
        }

        private Node copyTree() {
            Node copy = new Node(fixture, tag, null);
            copy.attributes.putAll(attributes);
            copy.text = text;
            for (Node child : children) copy.children.add(child.copyTree());
            return copy;
        }

        @Override public void appendChild(Element child) { attach((Node) child, children.size()); }

        @Override public void insertBefore(Element child, Element before) {
            int index = children.indexOf(before);
            require(index >= 0, "insertion anchor is outside parent");
            attach((Node) child, index);
        }

        private void attach(Node child, int index) {
            if (child.tag.equals(fixture.failInsertionTag)) throw fixture.failure;
            child.references++;
            children.add(index, child);
        }

        @Override public void removeReference() {
            releaseCalls++;
            releaseOwnedReference();
        }

        private void releaseOwnedReference() {
            require(references > 0, "native reference released more than once");
            if (--references == 0) {
                for (Node child : children) child.releaseOwnedReference();
            }
        }
    }
}
