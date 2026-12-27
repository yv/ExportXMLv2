package exml.util;

import exml.GenericMarkable;
import exml.MarkableLevel;
import exml.MissingObjectException;
import exml.io.DocumentReader;
import exml.io.Fixup;
import exml.io.ReaderStackEntry;
import exml.io.XmlFactories;
import exml.objects.Attribute;
import exml.objects.GenericObject;
import exml.objects.ObjectSchema;
import exml.objects.Relation;
import exml.tueba.TuebaDocument;
import exml.tueba.TuebaTerminal;
import exml.tueba.TuebaTerminalSchema;

import javax.xml.stream.XMLEventReader;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.events.EndElement;
import javax.xml.stream.events.StartElement;
import javax.xml.stream.events.XMLEvent;
import java.io.*;
import java.util.*;

import static exml.io.DocumentReader.qname_xmlid;

/**
 *
 */
public class Exml2Cqp {
    static class SAttribute<M extends GenericMarkable> {
        List<Attribute<M, ?>> values=new ArrayList<>();
        String tag;
        public SAttribute(String t) {
            tag=t;
        }
    }
    List<Attribute<TuebaTerminal, ?>> _p_attrs;
    Map<String, SAttribute<?>> _s_attrs = new LinkedHashMap<>();
    PrintStream _out;
    private Stack<ReaderStackEntry> _openTags;

    public Exml2Cqp(List<Attribute<TuebaTerminal, ?>> pattrs, PrintStream out) {
        _p_attrs = pattrs;
        _out = out;
    }

    public void add_sattr(String exml_name, SAttribute<?> sattr) {
        _s_attrs.put(exml_name, sattr);
    }

    private void write_terminal(TuebaTerminal term, TuebaDocument doc) throws IOException {
        boolean at_start = true;
        for (Attribute<TuebaTerminal, ?> att: _p_attrs) {
            String s = att.getString(term, doc);
            if (!at_start) _out.print('\t');
            _out.print(s);
            at_start = false;
        }
        _out.print("\n");
    }

    private <M extends GenericMarkable> void push_markable(ObjectSchema<M> schema,StartElement elm) throws IOException {
        M new_m=schema.createMarkable();
        javax.xml.stream.events.Attribute qname_attr = elm.getAttributeByName(qname_xmlid);
        if (qname_attr != null) {
            new_m.setXMLId(qname_attr.getValue());
        }
        //setObjectAttributes(new_m,schema,elm);
        _out.print(String.format("<%s>\n", schema.getName()));
        _openTags.push(new ReaderStackEntry<M>(schema, new_m));
    }

    public void read_body(XMLEventReader xml_reader) throws XMLStreamException, IOException {
        TuebaDocument doc = new TuebaDocument();
        DocumentReader<TuebaTerminal> doc_reader = new DocumentReader<TuebaTerminal>(doc, xml_reader);
        _openTags = new Stack<ReaderStackEntry>();
        while (true) {
            XMLEvent ev=xml_reader.nextTag();
            if (ev.isStartElement()) {
                boolean is_a_rel=false;
                StartElement elm=ev.asStartElement();
                String tagname=elm.getName().getLocalPart();
                if ("word".equals(tagname)) {
                    TuebaTerminal new_term = doc_reader.make_terminal(elm);
                    write_terminal(new_term, doc);
                    ev=xml_reader.nextTag();
                    while (!ev.isEndElement()) {
                        // terminals should not have embedded nodes, but may have edges
                        StartElement sub=ev.asStartElement();
                        String relName=sub.getName().getLocalPart();
                        Relation relSchema;
                        // read close-tag for relation
                        ev=xml_reader.nextTag();
                        if (!ev.isEndElement()) {
                            throw new RuntimeException("not a closing tag:"+ev);
                        }
                        // read either close-tag for word or open tag for new edge
                        ev=xml_reader.nextTag();
                    }
                    continue;
                }
                // if the tag corresponds to a relation, put a new relation object
                else if (_openTags.size()>0) {
                    ReaderStackEntry<? extends GenericMarkable> entry= _openTags.get(_openTags.size()-1);
                    Relation relSchema;
                    relSchema=entry.schema.rels.get(tagname);
                    if (relSchema!=null) {
                        is_a_rel=true;
                        GenericObject relObj=relSchema.schema.createMarkable();
                        // read close-tag for relation
                        ev=xml_reader.nextTag();
                        if (!ev.isEndElement()) {
                            throw new RuntimeException("not a closing tag:"+ev);
                        }
                    }
                }
                // if the tag corresponds to a level, create/register new markable
                // and put on the stack
                if (!is_a_rel) {
                    ObjectSchema schema=doc.markableSchemaByName(tagname, true);

                    push_markable(schema, elm);
                }
            } else if (ev.isEndElement()) {
                EndElement elm=ev.asEndElement();
                String tagname=elm.getName().getLocalPart();
                // if we're finished with the body, break out of the loop
                if (_openTags.size()==0) {
                    if (!"body".equals(tagname)) {
                        throw new RuntimeException("body closed by "+tagname);
                    }
                    break;
                }
                // do something else
                ReaderStackEntry entry= _openTags.pop();
                _out.print(String.format("</%s>\n", tagname));
            }
        }
    }

    public static void main(String[] args) {
        List<Attribute<TuebaTerminal, ?>> p_attrs = new ArrayList<>();
        p_attrs.add(TuebaTerminalSchema.ATTR_word);
        p_attrs.add(TuebaTerminalSchema.ATTR_cat);
        Exml2Cqp app = new Exml2Cqp(p_attrs, System.out);
        for (String fname: args) {
            try {
                XMLInputFactory factory = XmlFactories.inputFactory();
                InputStream is = new FileInputStream(fname);
                XMLEventReader xml_reader = factory.createXMLEventReader(is);
                app.read_body(xml_reader);
            } catch (XMLStreamException | IOException ex) {
                ex.printStackTrace();
            }
        }
    }
}
