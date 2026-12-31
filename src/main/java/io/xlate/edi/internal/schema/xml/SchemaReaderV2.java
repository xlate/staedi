package io.xlate.edi.internal.schema.xml;

import static io.xlate.edi.internal.schema.StaEDISchemaFactory.unexpectedElement;

import java.util.Map;

import javax.xml.stream.XMLStreamReader;

import io.xlate.edi.internal.schema.SchemaReader;
import io.xlate.edi.internal.schema.StaEDISchemaFactory;
import io.xlate.edi.schema.EDISchemaException;
import io.xlate.edi.schema.EDIType;

public class SchemaReaderV2 extends SchemaReaderBase implements SchemaReader {

    public SchemaReaderV2(XMLStreamReader reader, Map<String, Object> properties) {
        super(StaEDISchemaFactory.XMLNS_V2, reader, properties);
    }

    @Override
    protected void readInclude(XMLStreamReader reader, Map<String, EDIType> types) throws EDISchemaException {
        // Included schema not supported in V2 Schema
        throw unexpectedElement(reader.getName(), reader);
    }

    @Override
    protected void readImplementation(XMLStreamReader reader, Map<String, EDIType> types) {
        // Implementations not supported in V2 Schema
    }

    @Override
    protected String readReferencedId(XMLStreamReader reader) {
        return reader.getAttributeValue(null, "ref");
    }
}
