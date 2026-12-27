package exml.objects;

import exml.GenericMarkable;
import exml.MissingObjectException;
import exml.annotations.EXMLAttribute;
import exml.annotations.EXMLRelation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Tests for the reflection/MethodHandle-based bean accessors. */
public class TestBeanAccessors {

    /** a bean whose attributes are exposed through getters and setters
     *  (the field-based case is covered by exml.io.BeanMarkable) */
    public static class MethodBean extends GenericMarkable {
        private String label;
        private String readOnly = "fixed";
        private List<NamedObject> kids = new ArrayList<>();

        public MethodBean(ObjectSchema<? extends MethodBean> schema) {
            super(schema);
        }

        @EXMLAttribute("label-x")
        public String getLabel() {
            return label;
        }

        public void setLabel(String label) {
            this.label = label;
        }

        public String getReadOnly() {
            return readOnly;
        }

        @EXMLRelation("children")
        public List<NamedObject> getKids() {
            return kids;
        }

        public void setKids(List<NamedObject> kids) {
            this.kids = kids;
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testGetterSetterAccessor() throws MissingObjectException {
        ObjectSchema<MethodBean> schema =
                BeanAccessors.getInstance().schemaForClass(MethodBean.class);
        assertNotNull(schema.getAttribute("label-x"),
                "the annotation renames the attribute");
        assertNull(schema.getAttribute("label"));

        MethodBean bean = schema.createMarkable();
        Attribute<MethodBean, String> label =
                (Attribute<MethodBean, String>) schema.getAttribute("label-x");
        label.putString(bean, "hello", null);
        assertEquals("hello", bean.getLabel(),
                "put must go through the setter");
        bean.setLabel("world");
        assertEquals("world", label.getString(bean, null),
                "get must go through the getter");
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testReadOnlyProperty() {
        ObjectSchema<MethodBean> schema =
                BeanAccessors.getInstance().schemaForClass(MethodBean.class);
        assertNotNull(schema.getAttribute("readOnly"));
        Attribute<MethodBean, String> readOnly =
                (Attribute<MethodBean, String>) schema.getAttribute("readOnly");
        MethodBean bean = schema.createMarkable();
        assertThrows(UnsupportedOperationException.class,
                () -> readOnly.accessor.put(bean, "x"));
    }

    @Test
    public void testSchemaIsCached() {
        ObjectSchema<MethodBean> one =
                BeanAccessors.getInstance().schemaForClass(MethodBean.class);
        ObjectSchema<MethodBean> two =
                BeanAccessors.getInstance().schemaForClass(MethodBean.class);
        assertSame(one, two,
                "the same class must always get the same schema (slot indices!)");
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void testRelationFromGetter() {
        ObjectSchema<MethodBean> schema =
                BeanAccessors.getInstance().schemaForClass(MethodBean.class);
        Relation children = schema.rels.get("children");
        assertNotNull(children, "a List<NamedObject> getter becomes a relation");
        MethodBean bean = schema.createMarkable();
        assertTrue(children.get_relation(bean).isEmpty());
    }
}
