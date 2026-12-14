import { Form, Formik } from 'formik';
import * as Yup from 'yup';
import { Button, Stack } from "@chakra-ui/react";
import { saveCustomer } from "../../services/client.js";
import { successNotification, errorNotification, errorMessage } from "../../services/notification.js";
import { MySelect, MyTextInput } from "./FormFields.jsx";

// Exported so the validation rules can be unit-tested without rendering anything.
export const createCustomerSchema = Yup.object({
    name: Yup.string()
        .max(15, 'Must be 15 characters or less')
        .required('Required'),
    email: Yup.string()
        .email('Invalid email address')
        .required('Required'),
    age: Yup.number()
        .min(16, 'Must be at least 16 years of age')
        .max(100, 'Must be less than 100 years of age')
        .required('Required'),
    password: Yup.string()
        .min(4, 'Must be 4 characters or more')
        .max(15, 'Must be 15 characters or less')
        .required('Required'),
    gender: Yup.string()
        .oneOf(['MALE', 'FEMALE'], 'Invalid gender')
        .required('Required'),
});

const CreateCustomerForm = ({ onSuccess }) => {
    return (
        <Formik
            initialValues={{
                name: '',
                email: '',
                age: 0,
                gender: '',
                password: ''
            }}
            validationSchema={createCustomerSchema}
            onSubmit={(customer, { setSubmitting }) => {
                setSubmitting(true);
                saveCustomer(customer)
                    .then(res => {
                        successNotification(
                            "Customer saved",
                            `${customer.name} was successfully saved`
                        )
                        onSuccess(res.headers["authorization"]);
                    }).catch(err => {
                        errorNotification(err.code, errorMessage(err))
                    }).finally(() => {
                        setSubmitting(false);
                    })
            }}
        >
            {({ isValid, isSubmitting }) => (
                <Form>
                    <Stack gap="24px">
                        <MyTextInput label="Name" name="name" type="text" placeholder="Jane" />
                        <MyTextInput label="Email Address" name="email" type="email" placeholder="jane@formik.com" />
                        <MyTextInput label="Age" name="age" type="number" placeholder="20" />
                        <MyTextInput label="Password" name="password" type="password" placeholder="pick a secure password" />
                        <MySelect label="Gender" name="gender">
                            <option value="">Select gender</option>
                            <option value="MALE">Male</option>
                            <option value="FEMALE">Female</option>
                        </MySelect>
                        <Button
                            type="submit"
                            colorPalette="teal"
                            disabled={!isValid || isSubmitting}
                            loading={isSubmitting}
                        >
                            Submit
                        </Button>
                    </Stack>
                </Form>
            )}
        </Formik>
    );
};

export default CreateCustomerForm;
