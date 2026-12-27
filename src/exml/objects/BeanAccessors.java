package exml.objects;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import exml.MissingObjectException;
import exml.annotations.EXMLAttribute;
import exml.annotations.EXMLRelation;
import exml.annotations.MarkableSchema;
import exml.simple.SimpleToken;
import exml.tueba.TuebaNEMarkable;
import exml.tueba.TuebaNodeInterface;

/**
 * BeanAccessors provides some magic glue such that you can use any
 * subclass of GenericMarkable or GenericTerminal with bean attributes
 * in a convenient fashion.
 *
 * Accessors are built from reflection plus {@link MethodHandle}s: no bytecode
 * is generated at run time, so this works the same on every Java version, in
 * JPMS modules and in closed-world (native) images, and the class loader is
 * not polluted with generated classes.
 *
 * Any class used here must either have a default constructor or one
 * that only uses an ObjectSchema parameter.
 * @author yannick
 *
 */
public class BeanAccessors {
	@SuppressWarnings("rawtypes")
	Map<Class,ObjectSchema> _schemas = new HashMap<Class,ObjectSchema>();
	static BeanAccessors instance = new BeanAccessors();

	public static BeanAccessors getInstance() {
		return instance;
	}

	static enum AccessorType {
		METHOD,
		FIELD;
	}

	static class BeanAccessor<E, V> {
		public AccessorType tp = null;
		public boolean isRelation;
		public Class<E> host_cls;
		public Class<V> val_cls;
		public Type val_type;
		/** the attribute name as it appears in an EXML file */
		public String attName;
		/** the Java property name (get<Prop>/set<Prop> or the field name) */
		public String propName;
		public IAccessor<E, V> accessor;

		/** creates an object describing a getX method */
		@SuppressWarnings("unchecked")
		public BeanAccessor(Method m, Class<E> cls) {
			EXMLAttribute att = m.getAnnotation(EXMLAttribute.class);
			EXMLRelation att2 = m.getAnnotation(EXMLRelation.class);
			tp = AccessorType.METHOD;
			host_cls = cls;
			val_cls = ((Class<V>)m.getReturnType());
			val_type = m.getGenericReturnType();
			propName = uncapitalize(m.getName().substring(3));
			attName = propName;
			if (att != null) {
				attName = att.value();
			}
			if (att2 != null) {
				isRelation = true;
				attName = att2.value();
			}
		}

		public BeanAccessor(Field f, Class<E> cls) {
			EXMLAttribute att = f.getAnnotation(EXMLAttribute.class);
			EXMLRelation att2 = f.getAnnotation(EXMLRelation.class);
			tp = AccessorType.FIELD;
			host_cls = cls;
			val_cls = ((Class<V>)f.getType());
			val_type = f.getGenericType();
			propName = f.getName();
			attName = propName;
			if (att != null) {
				attName = att.value();
			}
			if (att2 != null) {
				isRelation = true;
				attName = att2.value();
			}
		}

		public Class<?> memberType() {
			if (List.class.isAssignableFrom(val_cls)) {
				ParameterizedType t_lst = (ParameterizedType) val_type;
				Type t_mem = t_lst.getActualTypeArguments()[0];
				try {
					return (Class<?>) t_mem;
				} catch (ClassCastException ex) {
					return (Class<?>)((ParameterizedType) t_mem).getRawType();
				}
			} else {
				return null;
			}
		}

		public <M extends GenericObject> Relation<E,M> makeRelation() {
			Class<M> cls = (Class<M>)memberType();
			ObjectSchema<M> schema = instance.schemaForClass(cls);
			IAccessor<E, List<M>> acc = (IAccessor<E, List<M>>)accessor;
			return new Relation<E,M>(attName, acc, schema);
		}

		/** the Java property name as used by get<Prop>/set<Prop> */
		public String getPropName() {
			return propName;
		}
	}

	public static String capitalize(String s) {
		if (s == null || s.isEmpty()) {
			return s;
		}
		return Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}

	public static String uncapitalize(String s) {
		if (s == null || s.isEmpty()) {
			return s;
		}
		return Character.toLowerCase(s.charAt(0)) + s.substring(1);
	}

	/**
	 * an accessor that delegates to a getter/setter pair, or to a public field
	 */
	static class MethodHandleAccessor<E, V> implements IAccessor<E, V> {
		private final MethodHandle getter;
		private final MethodHandle setter;

		MethodHandleAccessor(MethodHandle getter, MethodHandle setter) {
			this.getter = getter;
			this.setter = setter;
		}

		@Override
		@SuppressWarnings("unchecked")
		public V get(E o) {
			if (getter == null) {
				throw new UnsupportedOperationException("attribute is not readable");
			}
			try {
				return (V) getter.invoke(o);
			} catch (Throwable ex) {
				throw new RuntimeException("Cannot read attribute", ex);
			}
		}

		@Override
		public void put(E o, V val) {
			if (setter == null) {
				throw new UnsupportedOperationException("attribute is not writable");
			}
			try {
				setter.invoke(o, val);
			} catch (Throwable ex) {
				throw new RuntimeException("Cannot write attribute", ex);
			}
		}
	}

	private static MethodHandle getterFor(Method m) {
		try {
			return MethodHandles.publicLookup().unreflect(m);
		} catch (IllegalAccessException ex) {
			throw new RuntimeException("Cannot build accessor for " + m, ex);
		}
	}

	/** finds set<Prop>(valType) on the bean, or null if the property is read-only */
	private static MethodHandle setterFor(Class<?> cls, String propName, Class<?> valType) {
		String setterName = "set" + capitalize(propName);
		for (Method m: cls.getMethods()) {
			if (!m.getName().equals(setterName)) {
				continue;
			}
			if (m.getParameterTypes().length != 1 || Modifier.isStatic(m.getModifiers())) {
				continue;
			}
			if (!m.getParameterTypes()[0].isAssignableFrom(boxed(valType))) {
				continue;
			}
			try {
				MethodHandle handle = MethodHandles.publicLookup().unreflect(m);
				return handle.asType(handle.type().changeParameterType(0, Object.class)
						.changeParameterType(1, Object.class)
						.changeReturnType(void.class));
			} catch (IllegalAccessException ex) {
				throw new RuntimeException("Cannot build accessor for " + m, ex);
			}
		}
		return null;
	}

	private static Class<?> boxed(Class<?> cls) {
		if (!cls.isPrimitive()) {
			return cls;
		}
		if (cls == int.class) return Integer.class;
		if (cls == long.class) return Long.class;
		if (cls == double.class) return Double.class;
		if (cls == float.class) return Float.class;
		if (cls == boolean.class) return Boolean.class;
		if (cls == short.class) return Short.class;
		if (cls == byte.class) return Byte.class;
		if (cls == char.class) return Character.class;
		return cls;
	}

	@SuppressWarnings("unchecked")
	public static <E,V> BeanAccessor<E,V> makeAccessor(Method m, Class<E> cls) {
		try {
			BeanAccessor<E,V> acc = new BeanAccessor<E,V>(m, cls);
			MethodHandle getter = getterFor(m);
			MethodHandle setter = setterFor(cls, acc.getPropName(), m.getReturnType());
			acc.accessor = new MethodHandleAccessor<E,V>(getter, setter);
			return acc;
		} catch (Exception ex) {
			throw new RuntimeException("Cannot build accessor",ex);
		}
	}

	@SuppressWarnings("unchecked")
	public static <E,V> BeanAccessor<E,V> makeAccessor(Field f, Class<E> cls) {
		try {
			BeanAccessor<E,V> acc = new BeanAccessor<E,V>(f, cls);
			MethodHandles.Lookup lookup = MethodHandles.publicLookup();
			MethodHandle getter = lookup.unreflectGetter(f);
			MethodHandle setter = Modifier.isFinal(f.getModifiers())
					? null : lookup.unreflectSetter(f);
			acc.accessor = new MethodHandleAccessor<E,V>(getter, setter);
			return acc;
		} catch (Exception ex) {
			throw new RuntimeException("Cannot build accessor",ex);
		}
	}

	public static <E> List<BeanAccessor<E,?>> getAccessors(Class<E> cls) {
		//TODO also treat public properties as attributes
		//TODO ignore properties with JsonIgnore annotation
		List<BeanAccessor<E,?>> result = new ArrayList<BeanAccessors.BeanAccessor<E,?>>();
		for (Method m: cls.getMethods()) {
			String m_name = m.getName();
			if (m_name.matches("get(Holes|Start|End|XMLId|Class)") &&
					(m.getModifiers() & Modifier.STATIC) == 0)
				continue;
			if(m.getName().startsWith("get") && m.getParameterTypes().length == 0
					&& !m.getDeclaringClass().equals(Object.class)) {
				result.add(makeAccessor(m, cls));
			}
		}
		for (Field f: cls.getFields()) {
			String f_name = f.getName();
			if ((f.getModifiers() & Modifier.PUBLIC) != 0 &&
					(f.getModifiers() & Modifier.STATIC) == 0 &&
					!f_name.matches("class")) {
				result.add(makeAccessor(f, cls));
			}
		}
		return result;
	}

	@SuppressWarnings({ "unchecked", "rawtypes" })
	public static <E extends GenericObject, V> List<Attribute<E, V>> addBeanAttributes(ObjectSchema<E> schema, Class<E> cls) {
		List<Attribute<E,V>> att = new ArrayList<Attribute<E,V>>();
		for (BeanAccessor acc: getAccessors(cls)) {
			Class<V> val_cls = acc.val_cls;
			if (acc.isRelation) {
				schema.addRelation(acc.makeRelation());
			} else {
				IConverter conv = null;
				if (val_cls == String.class) {
					conv =StringConverter.instance;
				} else if (NamedObject.class.isAssignableFrom(val_cls)) {
					conv = new ReferenceConverter<NamedObject>();
				} else if (val_cls.isEnum()) {
					conv = new JavaEnumConverter(val_cls);
				} else if (val_cls == List.class) {
					Class elm_type = (Class) ((ParameterizedType)acc.val_type).getActualTypeArguments()[0];
					if (NamedObject.class.isAssignableFrom(elm_type) ||
							TuebaNodeInterface.class.isAssignableFrom(elm_type)) {
						conv = new IDListConverter();
					} else {
						throw new RuntimeException("No list converter for class:"+elm_type.toString());
					}
				} else {
					throw new RuntimeException("No converter for class:"+val_cls.toString());
				}
				schema.addAttribute(new Attribute<E, V>(acc.attName, acc.accessor, conv));
			}
		}
		return att;
	}

	public static <E extends GenericObject> GenericObjectFactory<E> factoryForClass(final Class<E> cls) {
		return schema -> {
            try {
                try {
                    return cls.getDeclaredConstructor().newInstance();
                } catch (NoSuchMethodException | InstantiationException ex2) {
                        Constructor<E> c = cls.getConstructor(ObjectSchema.class);
                        return c.newInstance(schema);
                }
            } catch (Exception ex) {
                throw new RuntimeException("Cannot create", ex);}
        };
	}

	@SuppressWarnings("unchecked")
	public <E extends GenericObject> ObjectSchema<E> schemaForClass(final Class<E> cls) {
		ObjectSchema<E> result;
		result = _schemas.get(cls);
		if (result == null) {
			MarkableSchema schema_anno = cls.getAnnotation(MarkableSchema.class);
			if (schema_anno != null) {
				Class<? extends ObjectSchema> schema_cls = schema_anno.value();
				try {
					try {
						result = (ObjectSchema<E>) schema_anno.annotationType().getField("instance").get(null);
					} catch (NoSuchFieldException ex){
						result = schema_cls.getDeclaredConstructor().newInstance();
					}
				} catch (ReflectiveOperationException ex) {
					throw new RuntimeException("Cannot acquire schema instance: "+schema_cls.toString());
				}
			} else {
				result = new ObjectSchema<E>(cls.getSimpleName().toLowerCase(),
						cls,
						factoryForClass(cls));
				addBeanAttributes(result, cls);
			}
			_schemas.put(cls, result);
		}
		return result;
	}

	public static void main(String[] args) {
		ObjectSchema<TuebaNEMarkable> schema = instance.schemaForClass(TuebaNEMarkable.class);
		ObjectSchema<SimpleToken> token_schema = instance.schemaForClass(SimpleToken.class);
		ObjectSchema<SimpleToken> tokn_schema = instance.schemaForClass(SimpleToken.class);
		TuebaNEMarkable m = schema.createMarkable();
		m.setKind("ORG");
		@SuppressWarnings("unchecked")
		Attribute<TuebaNEMarkable, String> att =
			(Attribute<TuebaNEMarkable, String>) schema.getAttribute("type");
		System.out.println(att.getString(m, null));
		try {
			att.putString(m, "PER", null);
			System.out.println(m.getKind());
		} catch (MissingObjectException ex) {
			ex.printStackTrace();
		}
		SimpleToken tok = token_schema.createMarkable();
		tok.setWord("foo");
		@SuppressWarnings("unchecked")
		Attribute<SimpleToken, String> word =
			(Attribute<SimpleToken, String>) token_schema.getAttribute("word");
		System.out.println(word.getString(tok, null));
		try {
			word.putString(tok, "bar", null);
		} catch (MissingObjectException ex) {
			ex.printStackTrace();
		}
		System.out.println(tok.getWord());
	}
}
