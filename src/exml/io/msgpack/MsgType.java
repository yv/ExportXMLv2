package exml.io.msgpack;

/** The MessagePack value types that the EXML binary format uses.
 *  Named after the types of the MessagePack specification.
 */
public enum MsgType {
    NIL,
    BOOLEAN,
    INTEGER,
    FLOAT,
    STRING,
    BINARY,
    ARRAY,
    MAP,
    EXTENSION
}
