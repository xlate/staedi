package io.xlate.edi.internal.stream;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import javax.xml.XMLConstants;
import javax.xml.namespace.NamespaceContext;
import javax.xml.namespace.QName;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;

import io.xlate.edi.internal.ThrowingRunnable;
import io.xlate.edi.stream.EDINamespaces;
import io.xlate.edi.stream.EDIStreamException;
import io.xlate.edi.stream.EDIStreamWriter;
import io.xlate.edi.stream.EDIValidationException;

final class StaEDIXMLStreamWriter implements XMLStreamWriter {

    private static final QName INTERCHANGE = new QName(EDINamespaces.LOOPS, "INTERCHANGE");
    static final String ATTRIBUTE_STANDARD = "standard";
    static final String ATTRIBUTE_VERSION = "version";
    static final String MSG_INCOMPLETE_ATTRIBUTES = "The INTERCHANGE element requires both the standard and version attributes, or neither";

    static final String MSG_INVALID_COMPONENT_NAME = "Invalid component element name or position not given: %s";
    static final String MSG_INVALID_COMPONENT_POSITION = "Invalid/non-numeric component element position: %s";
    /** The most empty components written for positions not present in the XML, before each one that is */
    static final int MAX_SKIPPED_COMPONENTS = 99;
    static final String MSG_INVALID_ELEMENT_NAME = "Invalid element name or position not numeric: %s";
    static final String MSG_ILLEGAL_NONWHITESPACE = "Illegal non-whitespace characters";

    private final EDIStreamWriter ediWriter;

    private final Deque<QName> elementStack = new ArrayDeque<>();
    private QName previousElement;
    int lastElementPosition;
    int lastComponentPosition;

    /** The INTERCHANGE element is started, but its attributes may still be written */
    private boolean interchangePending = false;
    /** False when the application started the interchange using the EDI writer */
    private boolean interchangeStarted = false;
    private String interchangeStandard;
    private String interchangeVersion;

    private NamespaceContext namespaceContext;
    private final Deque<Map<String, String>> namespaceStack = new ArrayDeque<>();

    StaEDIXMLStreamWriter(EDIStreamWriter ediWriter) {
        this.ediWriter = ediWriter;
        namespaceStack.push(new HashMap<>()); // Root namespace scope
    }

    void execute(ThrowingRunnable<Exception> task) throws XMLStreamException {
        ThrowingRunnable.run(task, XMLStreamException::new);
    }

    boolean repeatedElement(QName name, QName previousElement) {
        if (previousElement == null) {
            return false;
        }

        if (name.equals(previousElement)) {
            return true;
        }

        return name.getLocalPart().equals(previousElement.getLocalPart());
    }

    int getPosition(QName name, boolean component) throws XMLStreamException {
        int position;
        String localPart = name.getLocalPart();

        if (component) {
            int componentIdx = localPart.indexOf('-');

            if (componentIdx < 2) {
                throw new XMLStreamException(String.format(MSG_INVALID_COMPONENT_NAME, name));
            }

            try {
                position = Integer.parseInt(localPart.substring(componentIdx + 1));
            } catch (NumberFormatException e) {
                throw new XMLStreamException(String.format(MSG_INVALID_COMPONENT_POSITION, name));
            }
        } else {
            try {
                position = Integer.parseInt(localPart.substring(localPart.length() - 2));
            } catch (NumberFormatException e) {
                throw new XMLStreamException(String.format(MSG_INVALID_ELEMENT_NAME, name));
            }
        }

        return position;
    }

    /** Start the interchange once all attributes of the INTERCHANGE element are known */
    void startPendingInterchange() throws XMLStreamException {
        if (!interchangePending) {
            return;
        }

        final boolean start = !isInterchangeStarted();

        if (start) {
            startInterchange();
        }

        interchangeStarted = start;
        interchangePending = false;
    }

    private boolean isInterchangeStarted() {
        return ediWriter instanceof StaEDIStreamWriter && ((StaEDIStreamWriter) ediWriter).isInterchangeStarted();
    }

    private void startInterchange() throws XMLStreamException {
        final boolean attributesPresent = interchangeStandard != null || interchangeVersion != null;

        // The attributes select a control schema, so they are not used when the application has set one
        if (!attributesPresent || ediWriter.getControlSchema() != null) {
            execute(ediWriter::startInterchange);
        } else if (interchangeStandard == null || interchangeVersion == null) {
            throw new XMLStreamException(MSG_INCOMPLETE_ATTRIBUTES);
        } else {
            execute(() -> ediWriter.startInterchange(interchangeStandard, interchangeVersion.split("\\.")));
        }
    }

    void writeStart(QName name) throws XMLStreamException {
        startPendingInterchange();

        switch (name.getNamespaceURI()) {
        case EDINamespaces.COMPOSITES:
            lastComponentPosition = 0;
            writeElementStart(name);
            break;
        case EDINamespaces.ELEMENTS:
            if (EDINamespaces.COMPOSITES.equals(elementStack.element().getNamespaceURI())) {
                writeComponentStart(name);
            } else {
                writeElementStart(name);
            }
            break;
        case EDINamespaces.LOOPS:
            // Other loops are implicit when writing
            if (INTERCHANGE.equals(name)) {
                interchangePending = true;
                interchangeStandard = null;
                interchangeVersion = null;
            }
            elementStack.push(name);
            break;
        case EDINamespaces.SEGMENTS:
            lastElementPosition = 0;
            lastComponentPosition = 0;
            execute(() -> ediWriter.writeStartSegment(name.getLocalPart()));
            elementStack.push(name);
            break;
        default:
            break;
        }

        namespaceStack.push(new HashMap<>());
    }

    /**
     * Write an empty element or component for a position not present in the XML. The
     * application is not able to end it when it is rejected, so it is ended here.
     */
    void writeSkipped(ThrowingRunnable<Exception> writeEmpty, ThrowingRunnable<Exception> end) throws XMLStreamException {
        try {
            execute(writeEmpty);
        } catch (XMLStreamException e) {
            if (e.getCause() instanceof EDIValidationException) {
                execute(end);
            }
            throw e;
        }
    }

    /** A component is not opened when its composite is rejected */
    void endOpenComponent() throws EDIStreamException {
        if (ediWriter.getLocation().getComponentPosition() > 0) {
            ediWriter.endComponent();
        }
    }

    void writeComponentStart(QName name) throws XMLStreamException {
        int position = getPosition(name, true);

        if (position - lastComponentPosition - 1 > MAX_SKIPPED_COMPONENTS) {
            throw new XMLStreamException(String.format(MSG_INVALID_COMPONENT_POSITION, name));
        }

        while (position > lastComponentPosition + 1) {
            lastComponentPosition++;
            writeSkipped(ediWriter::writeEmptyComponent, this::endOpenComponent);
        }

        execute(ediWriter::startComponent);
        lastComponentPosition++;
        elementStack.push(name);
    }

    void writeElementStart(QName name) throws XMLStreamException {
        int position = getPosition(name, false);

        while (position > lastElementPosition + 1) {
            lastElementPosition++;
            writeSkipped(ediWriter::writeEmptyElement, ediWriter::endElement);
        }

        if (repeatedElement(name, previousElement)) {
            execute(ediWriter::writeRepeatElement);
        } else {
            execute(ediWriter::writeStartElement);
        }

        lastElementPosition++;
        elementStack.push(name);
    }

    void writeEnd() throws XMLStreamException {
        startPendingInterchange();
        QName name = elementStack.remove();

        try {
            writeEnd(name);
        } catch (XMLStreamException e) {
            // Remains open in the EDI writer, to be ended again if the application continues
            elementStack.push(name);
            throw e;
        }

        namespaceStack.remove();
    }

    void writeEnd(QName name) throws XMLStreamException {
        switch (name.getNamespaceURI()) {
        case EDINamespaces.COMPOSITES:
            execute(ediWriter::endElement);
            previousElement = name;
            break;
        case EDINamespaces.ELEMENTS:
            if (EDINamespaces.COMPOSITES.equals(elementStack.element().getNamespaceURI())) {
                execute(ediWriter::endComponent);
            } else {
                execute(ediWriter::endElement);
                previousElement = name;
            }
            break;
        case EDINamespaces.LOOPS:
            // Other loops are implicit when writing
            if (interchangeStarted && INTERCHANGE.equals(name)) {
                execute(ediWriter::endInterchange);
                interchangeStarted = false;
            }
            break;
        case EDINamespaces.SEGMENTS:
            previousElement = null;
            execute(ediWriter::writeEndSegment);
            break;
        default:
            break;
        }
    }

    @Override
    public void writeStartElement(String localName) throws XMLStreamException {
        String uri;
        String local;
        String prefix;
        int idx = localName.indexOf(':');

        if (idx >= 0) {
            prefix = localName.substring(0, idx);
            local = localName.substring(idx + 1);
            uri = getNamespaceURI(prefix);
        } else {
            prefix = "";
            local = localName;
            uri = getNamespaceURI(XMLConstants.DEFAULT_NS_PREFIX);
        }

        if (INTERCHANGE.getLocalPart().equals(local)) {
            writeStart(INTERCHANGE);
        } else {
            if (uri == null || uri.isEmpty()) {
                throw new XMLStreamException("Element " + localName + " has an undefined namespace");
            }

            writeStart(new QName(uri, local, prefix));
        }
    }

    @Override
    public void writeStartElement(String namespaceURI, String localName) throws XMLStreamException {
        writeStart(new QName(namespaceURI, localName));
    }

    @Override
    public void writeStartElement(String prefix, String localName, String namespaceURI) throws XMLStreamException {
        writeStart(new QName(namespaceURI, localName, prefix));
    }

    @Override
    public void writeEmptyElement(String namespaceURI, String localName) throws XMLStreamException {
        writeStartElement(namespaceURI, localName);
        writeEnd();
    }

    @Override
    public void writeEmptyElement(String prefix, String localName, String namespaceURI) throws XMLStreamException {
        writeStartElement(prefix, localName, namespaceURI);
        writeEnd();
    }

    @Override
    public void writeEmptyElement(String localName) throws XMLStreamException {
        writeStartElement(localName);
        writeEnd();
    }

    @Override
    public void writeEndElement() throws XMLStreamException {
        writeEnd();
    }

    @Override
    public void writeEndDocument() throws XMLStreamException {
        while (!elementStack.isEmpty()) {
            writeEnd();
        }

        if (isInterchangeStarted()) {
            // Started by the application using the EDI writer
            execute(ediWriter::endInterchange);
        }
    }

    @Override
    public void close() throws XMLStreamException {
        execute(ediWriter::close);
    }

    @Override
    public void flush() throws XMLStreamException {
        execute(ediWriter::flush);
    }

    @Override
    public void writeAttribute(String localName, String value) throws XMLStreamException {
        if (interchangePending && ATTRIBUTE_STANDARD.equals(localName)) {
            interchangeStandard = value;
        } else if (interchangePending && ATTRIBUTE_VERSION.equals(localName)) {
            interchangeVersion = value;
        } else {
            throw new UnsupportedOperationException();
        }
    }

    @Override
    public void writeAttribute(String prefix,
                               String namespaceURI,
                               String localName,
                               String value)
            throws XMLStreamException {
        writeAttribute(namespaceURI, localName, value);
    }

    @Override
    public void writeAttribute(String namespaceURI, String localName, String value) throws XMLStreamException {
        if (namespaceURI != null && !namespaceURI.isEmpty()) {
            throw new UnsupportedOperationException();
        }
        writeAttribute(localName, value);
    }

    @Override
    public void writeNamespace(String prefix, String namespaceURI) throws XMLStreamException {
        // No operation - ignored
    }

    @Override
    public void writeDefaultNamespace(String namespaceURI) throws XMLStreamException {
        // No operation - ignored
    }

    @Override
    public void writeComment(String data) throws XMLStreamException {
        // No operation - ignored
    }

    @Override
    public void writeProcessingInstruction(String target) throws XMLStreamException {
        throw new UnsupportedOperationException();
    }

    @Override
    public void writeProcessingInstruction(String target, String data) throws XMLStreamException {
        throw new UnsupportedOperationException();
    }

    @Override
    public void writeCData(String data) throws XMLStreamException {
        writeCharacters(data);
    }

    @Override
    public void writeDTD(String dtd) throws XMLStreamException {
        throw new UnsupportedOperationException();
    }

    @Override
    public void writeEntityRef(String name) throws XMLStreamException {
        throw new UnsupportedOperationException();
    }

    @Override
    public void writeStartDocument() throws XMLStreamException {
        // No operation - the interchange is started by the INTERCHANGE element
    }

    @Override
    public void writeStartDocument(String version) throws XMLStreamException {
        writeStartDocument();
    }

    @Override
    public void writeStartDocument(String encoding, String version) throws XMLStreamException {
        writeStartDocument();
    }

    @Override
    public void writeCharacters(String text) throws XMLStreamException {
        if (EDINamespaces.ELEMENTS.equals(elementStack.element().getNamespaceURI())) {
            execute(() -> ediWriter.writeElementData(text));
        } else {
            for (int i = 0, m = text.length(); i < m; i++) {
                if (!Character.isWhitespace(text.charAt(i))) {
                    throw new XMLStreamException(MSG_ILLEGAL_NONWHITESPACE);
                }
            }
        }

    }

    @Override
    public void writeCharacters(char[] text, int start, int len) throws XMLStreamException {
        if (EDINamespaces.ELEMENTS.equals(elementStack.element().getNamespaceURI())) {
            execute(() -> ediWriter.writeElementData(text, start, start + len));
        } else {
            for (int i = start, m = start + len; i < m; i++) {
                if (!Character.isWhitespace(text[i])) {
                    throw new XMLStreamException(MSG_ILLEGAL_NONWHITESPACE);
                }
            }
        }
    }

    @Override
    public String getPrefix(String uri) throws XMLStreamException {
        return namespaceStack.stream()
                             .filter(m -> m.containsValue(uri))
                             .flatMap(m -> m.entrySet().stream())
                             .filter(e -> e.getValue().equals(uri))
                             .map(Map.Entry::getKey)
                             .findFirst()
                             .orElseGet(() -> getContextPrefix(uri));
    }

    String getNamespaceURI(String prefix) {
        return namespaceStack.stream()
                             .filter(m -> m.containsKey(prefix))
                             .map(m -> m.get(prefix))
                             .findFirst()
                             .orElseGet(() -> getContextNamespaceURI(prefix));
    }

    String getContextNamespaceURI(String prefix) {
        if (namespaceContext != null) {
            return namespaceContext.getNamespaceURI(prefix);
        }
        return null;
    }

    String getContextPrefix(String uri) {
        if (namespaceContext != null) {
            return namespaceContext.getPrefix(uri);
        }
        return null;
    }

    @Override
    public void setPrefix(String prefix, String uri) throws XMLStreamException {
        Objects.requireNonNull(prefix);
        if (uri != null) {
            namespaceStack.element().put(prefix, uri);
        } else {
            namespaceStack.element().remove(prefix);
        }
    }

    @Override
    public void setDefaultNamespace(String uri) throws XMLStreamException {
        setPrefix(XMLConstants.DEFAULT_NS_PREFIX, uri);
    }

    @Override
    public void setNamespaceContext(NamespaceContext context) throws XMLStreamException {
        if (this.namespaceContext != null) {
            throw new XMLStreamException("NamespaceContext has already been set");
        }

        if (!elementStack.isEmpty()) {
            throw new XMLStreamException("NamespaceContext must only be called at the start of the document");
        }

        this.namespaceContext = Objects.requireNonNull(context);

        // Clear the root contexts (per setNamespaceContext JavaDoc)
        namespaceStack.getLast().clear();
    }

    @Override
    public NamespaceContext getNamespaceContext() {
        return namespaceContext;
    }

    @Override
    public Object getProperty(String name) {
        throw new IllegalArgumentException("Properties not supported");
    }

}
