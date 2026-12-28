import SidebarWithHeader from "./components/shared/SideBar.jsx";
import { Heading } from "@chakra-ui/react";

const Home = () => {
    return (
        <SidebarWithHeader>
            <Heading as="h1" fontSize="6xl" lineHeight="1.2">Dashboard</Heading>
        </SidebarWithHeader>
    );
};

export default Home;
