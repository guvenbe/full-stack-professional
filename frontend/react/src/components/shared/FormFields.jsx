// Formik + Chakra v3 field helpers (were copy-pasted in 3 files before).
// v2 FormLabel / Alert+AlertIcon  ->  v3 Field.Root / Field.Label / Field.ErrorText
// v2 <Select>                     ->  v3 <NativeSelect.Root><NativeSelect.Field>
import { useField } from 'formik';
import { Field, Input, NativeSelect } from '@chakra-ui/react';

export const MyTextInput = ({ label, ...props }) => {
    // useField() returns [formik.getFieldProps(), formik.getFieldMeta()]
    const [field, meta] = useField(props);
    const invalid = Boolean(meta.touched && meta.error);
    return (
        <Field.Root invalid={invalid}>
            <Field.Label>{label}</Field.Label>
            <Input className="text-input" {...field} {...props} />
            <Field.ErrorText role="alert">{meta.error}</Field.ErrorText>
        </Field.Root>
    );
};

export const MySelect = ({ label, children, ...props }) => {
    const [field, meta] = useField(props);
    const invalid = Boolean(meta.touched && meta.error);
    return (
        <Field.Root invalid={invalid}>
            <Field.Label>{label}</Field.Label>
            <NativeSelect.Root>
                <NativeSelect.Field {...field} {...props}>
                    {children}
                </NativeSelect.Field>
                <NativeSelect.Indicator />
            </NativeSelect.Root>
            <Field.ErrorText role="alert">{meta.error}</Field.ErrorText>
        </Field.Root>
    );
};
