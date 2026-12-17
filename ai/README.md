# Environment configuration

## Prepare environment

- Install CMake
- Install NDK and configure `ANDROID_NDK` environment variables

## git submodule

Execute the following command in the project root directory to initialize the submodule:

```bash
git submodule update --init --recursive
```

Note: This command must be executed in the root directory of the git repository (`rikkalaw/`), not in the `src/main/cpp/mnn` directory.

## Build libMNN.so

Enter the `src/main/cpp/mnn` directory and execute the following command:

```bash
./build.sh
```
