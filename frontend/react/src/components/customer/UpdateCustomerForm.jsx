import { Form, Formik } from 'formik';
import * as Yup from 'yup';
import { Box, Button, Image, Stack, Text, VStack } from "@chakra-ui/react";
import { customerProfilePictureUrl, updateCustomer, uploadCustomerProfilePicture } from "../../services/client.js";
import { errorNotification, errorMessage, successNotification } from "../../services/notification.js";
import { useCallback } from "react";
import { useDropzone } from "react-dropzone";
import { MyTextInput } from "../shared/FormFields.jsx";

const MyDropzone = ({ customerId, fetchCustomers }) => {
    const onDrop = useCallback(acceptedFiles => {
        const formData = new FormData();
        formData.append("file", acceptedFiles[0])

        uploadCustomerProfilePicture(customerId, formData)
            .then(() => {
                successNotification("Success", "Profile picture uploaded")
                fetchCustomers()
            }).catch(() => {
                errorNotification("Error", "Profile picture failed upload")
            })
    }, [customerId, fetchCustomers])

    const { getRootProps, getInputProps, isDragActive } = useDropzone({
        onDrop,
        accept: { 'image/*': [] },
        multiple: false,
    })

    return (
        <Box {...getRootProps()}
             w="100%"
             textAlign="center"
             borderWidth="2px"
             borderStyle="dashed"
             borderColor="border"
             rounded="md"
             p={6}
             cursor="pointer"
             data-testid="profile-dropzone">
            <input {...getInputProps()} />
            <Text>
                {isDragActive
                    ? "Drop the picture here ..."
                    : "Drag 'n' drop picture here, or click to select picture"}
            </Text>
        </Box>
    )
}

const UpdateCustomerForm = ({ fetchCustomers, initialValues, customerId }) => {
    return (
        <>
            <VStack gap="5" mb="5">
                <Image
                    borderRadius="full"
                    boxSize="150px"
                    objectFit="cover"
                    alt="Profile picture"
                    src={customerProfilePictureUrl(customerId)}
                />
                <MyDropzone customerId={customerId} fetchCustomers={fetchCustomers} />
            </VStack>
            <Formik
                initialValues={initialValues}
                validationSchema={Yup.object({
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
                })}
                onSubmit={(updatedCustomer, { setSubmitting }) => {
                    setSubmitting(true);
                    updateCustomer(customerId, updatedCustomer)
                        .then(() => {
                            successNotification(
                                "Customer updated",
                                `${updatedCustomer.name} was successfully updated`
                            )
                            fetchCustomers();
                        }).catch(err => {
                            errorNotification(err.code, errorMessage(err))
                        }).finally(() => {
                            setSubmitting(false);
                        })
                }}
            >
                {({ isValid, isSubmitting, dirty }) => (
                    <Form>
                        <Stack gap="24px">
                            <MyTextInput label="Name" name="name" type="text" placeholder="Jane" />
                            <MyTextInput label="Email Address" name="email" type="email" placeholder="jane@formik.com" />
                            <MyTextInput label="Age" name="age" type="number" placeholder="20" />
                            <Button
                                type="submit"
                                colorPalette="teal"
                                disabled={!(isValid && dirty) || isSubmitting}
                                loading={isSubmitting}
                            >
                                Submit
                            </Button>
                        </Stack>
                    </Form>
                )}
            </Formik>
        </>
    );
};

export default UpdateCustomerForm;
