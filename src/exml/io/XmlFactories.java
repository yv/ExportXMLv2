package exml.io;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLOutputFactory;

/**
 * The StAX factories, one per thread.
 *
 * <p><code>XMLInputFactory.newInstance()</code> looks up the provider through
 * the service loader on every call, which costs several milliseconds per
 * document and dominates the reading time of small files. Factories are not
 * required to be thread-safe, hence one instance per thread.
 */
public final class XmlFactories {
    private static final ThreadLocal<XMLInputFactory> INPUT =
            ThreadLocal.withInitial(XMLInputFactory::newInstance);
    private static final ThreadLocal<XMLOutputFactory> OUTPUT =
            ThreadLocal.withInitial(XMLOutputFactory::newInstance);

    private XmlFactories() {
    }

    public static XMLInputFactory inputFactory() {
        return INPUT.get();
    }

    public static XMLOutputFactory outputFactory() {
        return OUTPUT.get();
    }
}
