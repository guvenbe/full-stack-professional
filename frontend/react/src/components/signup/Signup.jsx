import { useAuth } from "../context/AuthContext.jsx";
import { Link as RouterLink, useNavigate } from "react-router";
import { useEffect } from "react";
import { Flex, Heading, Image, Link, Stack } from "@chakra-ui/react";
import CreateCustomerForm from "../shared/CreateCustomerForm.jsx";
import { AuthHero } from "../login/Login.jsx";

const Signup = () => {
    const { customer, setCustomerFromToken } = useAuth();
    const navigate = useNavigate();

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
                    <Heading fontSize="2xl" mb={15}>Register for an account</Heading>
                    <CreateCustomerForm onSuccess={(token) => {
                        localStorage.setItem("access_token", token);
                        setCustomerFromToken();
                        navigate("/dashboard");
                    }} />
                    <Link asChild color="blue.500">
                        <RouterLink to="/">Have an account? Login now.</RouterLink>
                    </Link>
                </Stack>
            </Flex>
            <AuthHero />
        </Stack>
    );
};

export default Signup;
