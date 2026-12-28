/// <reference types="vitest/config" />
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// https://vite.dev/config/
export default defineConfig({
    plugins: [react()],
    build: {
        // Vite 8 bundles with Rolldown: split vendor code so no chunk exceeds 500 kB
        rolldownOptions: {
            output: {
                codeSplitting: {
                    groups: [
                        { name: 'chakra', test: /node_modules[\\/](@chakra-ui|@ark-ui|@zag-js|@emotion|@pandacss)/ },
                        { name: 'vendor', test: /node_modules/ },
                    ],
                },
            },
        },
    },
    // Vitest reads the same config file - one place for both tools.
    test: {
        environment: 'jsdom',
        globals: true,
        setupFiles: ['./src/test/setup.js'],
        include: ['src/**/*.{test,spec}.{js,jsx}'],
        // Playwright specs live in e2e/ and must not be picked up by Vitest
        exclude: ['node_modules', 'dist', 'e2e/**'],
        css: false,
        coverage: {
            provider: 'v8',
            reporter: ['text', 'html', 'lcov'],
            include: ['src/**/*.{js,jsx}'],
            exclude: ['src/test/**', 'src/main.jsx', 'src/**/*.test.{js,jsx}'],
        },
    },
})
