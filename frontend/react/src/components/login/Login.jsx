import {
    Button,
    Flex,
    Heading,
    Image,
    Link,
    Stack,
    Text,
} from '@chakra-ui/react';
import { Formik, Form } from "formik";
import * as Yup from 'yup';
import { useAuth } from "../context/AuthContext.jsx";
import { errorMessage, errorNotification } from "../../services/notification.js";
import { Link as RouterLink, useNavigate } from "react-router";
import { useEffect } from "react";
import { MyTextInput } from "../shared/FormFields.jsx";

export const loginSchema = Yup.object({
    username: Yup.string()
        .email("Must be valid email")
        .required("Email is required"),
    password: Yup.string()
        .max(20, "Password cannot be more than 20 characters")
        .required("Password is required")
});

const LoginForm = () => {
    const { login } = useAuth();
    const navigate = useNavigate();

    return (
        <Formik
            validateOnMount={true}
            validationSchema={loginSchema}
            initialValues={{ username: '', password: '' }}
            onSubmit={(values, { setSubmitting }) => {
                setSubmitting(true);
                login(values).then(() => {
                    navigate("/dashboard");
                }).catch(err => {
                    errorNotification(err.code, errorMessage(err));
                }).finally(() => {
                    setSubmitting(false);
                });
            }}>

            {({ isValid, isSubmitting }) => (
                <Form>
                    <Stack mt={15} gap={15}>
                        <MyTextInput
                            label="Email"
                            name="username"
                            type="email"
                            placeholder="hello@amigoscode.com"
                        />
                        <MyTextInput
                            label="Password"
                            name="password"
                            type="password"
                            placeholder="Type your password"
                        />
                        <Button
                            type="submit"
                            colorPalette="blue"
                            disabled={!isValid || isSubmitting}
                            loading={isSubmitting}>
                            Login
                        </Button>
                    </Stack>
                </Form>
            )}
        </Formik>
    );
};

export const AuthHero = () => (
    <Flex
        flex={1}
        p={10}
        flexDirection="column"
        alignItems="center"
        justifyContent="center"
        // v2: bgGradient={{sm: 'linear(to-r, blue.600, purple.600)'}}
        // v3: direction + gradientFrom/gradientTo
        bgGradient={{ sm: 'to-r' }}
        gradientFrom="blue.600"
        gradientTo="purple.600"
    >
        <Text fontSize="6xl" color="white" fontWeight="bold" mb={5}>
            <Link target="_blank" href="https://amigoscode.com/courses" color="white">
                Enrol Now
            </Link>
        </Text>
        <Image
            alt="Login Image"
            objectFit="scale-down"
            src="https://user-images.githubusercontent.com/40702606/215539167-d7006790-b880-4929-83fb-c43fa74f429e.png"
        />
    </Flex>
);

const Login = () => {
    const { customer } = useAuth();
    const navigate = useNavigate();

    // already logged in? skip the login page
    useEffect(() => {
        if (customer) {
            navigate("/dashboard", { replace: true });
        }
    }, [customer, navigate]);

    return (
        <Stack minH="100vh" direction={{ base: 'column', md: 'row' }}>
            <Flex p={8} flex={1} alignItems="center" justifyContent="center">
                <Stack gap={4} w="full" maxW="md">
                    <Image
                        src="https://user-images.githubusercontent.com/40702606/210880158-e7d698c2-b19a-4057-b415-09f48a746753.png"
                        boxSize="200px"
                        alt="Amigoscode Logo"
                        alignSelf="center"
                    />
                    <Heading fontSize="2xl" mb={15}>Sign in to your account</Heading>
                    <LoginForm />
                    <Link asChild color="blue.500">
                        <RouterLink to="/signup">Dont have an account? Signup now.</RouterLink>
                    </Link>
                </Stack>
            </Flex>
            <AuthHero />
        </Stack>
    );
};

export default Login;
