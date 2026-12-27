package exml.io;

import exml.GenericMarkable;
import exml.objects.ObjectSchema;

/** A markable class whose attributes are declared as public fields, so that
 * the bytecode-generated accessors in exml.objects.BeanAccessors are used.
 */
public class BeanMarkable extends GenericMarkable {
    public String label;

    public BeanMarkable(ObjectSchema<? extends BeanMarkable> schema) {
        super(schema);
    }
}
