# Instructions for using the permission management library

This is a complete Android runtime permission request library that supports automatically displaying permission request reason dialogs.

## Main features

- 🎯 **Declarative API**: Use Compose style declarative permission management
- 🔄 **Status Management**: Automatically track permission status changes
- 💬 **Smart Dialog**: Automatically display the reason for permission request
- 🎨 **Material Design 3**: Follow the latest design specifications
- 🔧 **Flexible Configuration**: Supports required/optional permission classification
- 🔄 **Life cycle awareness**: Automatically refresh the permission status when the application returns from the background to the foreground
- ⚡ **Permanent Denial Handling**: Intelligently handle permanently denied permissions and guide users to the settings page

## Basic use

### 1. single permission

```kotlin
@Composable
fun CameraScreen() {
    val cameraPermission = rememberPermissionState(
        permission = Manifest.permission.CAMERA,
        usage = { 
            Text(
                text = "Camera permission is required to take photos and record videos",
                style = MaterialTheme.typography.bodyMedium
            )
        },
        required = true
    )
    
    PermissionManager(permissionState = cameraPermission) {
        PermissionCheck(
            permissionState = cameraPermission,
            onGranted = {
                // Permission has been granted, display the camera interface
                CameraContent()
            },
            onDenied = { state ->
                // Permission denied, display custom content
                Button(onClick = { state.requestPermissions() }) {
                    Text("Request camera permission")
                }
            }
        )
    }
}
```

### 2. Multiple permissions

```kotlin
@Composable
fun MediaScreen() {
    val mediaPermissions = rememberPermissionState(
        permissions = setOf(
            PermissionInfo(
                permission = Manifest.permission.CAMERA,
                usage = { 
                    Text("Camera permission is required to take pictures")
                },
                required = true
            ),
            PermissionInfo(
                permission = Manifest.permission.RECORD_AUDIO,
                usage = { 
                    Text("Recording permission is required to record video")
                },
                required = false
            ),
            PermissionInfo(
                permission = Manifest.permission.READ_EXTERNAL_STORAGE,
                usage = { 
                    Text("Storage permission is required to save media files")
                },
                required = true
            )
        )
    )
    
    PermissionManager(permissionState = mediaPermissions) {
        when {
            mediaPermissions.allRequiredPermissionsGranted -> {
                // All required permissions granted
                MediaContent(hasAudioPermission = mediaPermissions.permissionStates[Manifest.permission.RECORD_AUDIO] == PermissionStatus.Granted)
            }
            else -> {
                //Display permission request interface
                Column {
                    Text("Permission required to continue")
                    Button(onClick = { mediaPermissions.requestPermissions() }) {
                        Text("Request permission")
                    }
                }
            }
        }
    }
}
```

### 3. Permission status check

```kotlin
@Composable
fun PermissionStatusExample() {
    val permissionState = rememberPermissionState(...)
    
    // Check all permissions
    if (permissionState.allPermissionsGranted) {
        Text("All permissions granted")
    }
    
    // Check required permissions
    if (permissionState.allRequiredPermissionsGranted) {
        Text("Required permissions have been granted")
    }
    
    // Check individual permissions
    when (permissionState.permissionStates[Manifest.permission.CAMERA]) {
        PermissionStatus.Granted -> Text("Camera permission has been granted")
        PermissionStatus.Denied -> Text("Camera permission denied")
        PermissionStatus.DeniedPermanently -> Text("Camera permission is permanently denied")
        PermissionStatus.NotRequested -> Text("Camera permission not requested")
        null -> Text("Permission status unknown")
    }
}
```

### 4. Manual permission management

```kotlin
@Composable
fun ManualPermissionExample() {
    val permissionState = rememberPermissionState(...)
    
    Column {
        Button(onClick = { 
            // Request all permissions
            permissionState.requestPermissions() 
        }) {
            Text("Requesting all permissions")
        }
        
        Button(onClick = { 
            //Request specific permissions
            permissionState.requestPermission(Manifest.permission.CAMERA) 
        }) {
            Text("Request camera permission")
        }
        
        Button(onClick = { 
            // Jump to application settings
            permissionState.openAppSettings() 
        }) {
            Text("Go to settings")
        }
        
        Button(onClick = { 
            //Update permission status
            permissionState.updatePermissionStates() 
        }) {
            Text("Refresh permission status")
        }
    }
}
```

## API reference

### PermissionInfo

```kotlin
data class PermissionInfo(
    val permission: String, // Android permission string
    val usage: @Composable () -> Unit, // Permission usage instructions
    val required: Boolean = false // Is it a required permission?
)
```

### PermissionState

Main attributes:
- `permissionStates: Map<String, PermissionStatus>` - Permission status mapping
- `allPermissionsGranted: Boolean` - Are all permissions granted?
- `allRequiredPermissionsGranted: Boolean` - Are all required permissions granted?
- `deniedPermissions: List<PermissionInfo>` - Denied permission list

Main methods:
- `requestPermissions()` - Request all unauthorized permissions
- `requestPermission(permission: String)` - Request specific permissions
- `updatePermissionStates()` - Update permission status
- `refreshPermissionStates()` - Forced refresh of permission status (used when life cycle changes)
- `openAppSettings()` - Jump to the application settings page

### PermissionStatus

```kotlin
enum class PermissionStatus {
    NotRequested, // Not requested
    Granted, // authorized
    Denied, // Denied but can request again
    DeniedPermanently // Denied and user chooses "Don't ask again"
}
```

## Things to note

1. **Activity Requirements**: `rememberPermissionState` must be used in `ComponentActivity`
2. **Permission Statement**: Make sure the required permissions are declared in `AndroidManifest.xml`
3. **Life cycle awareness**: Permission status will be automatically refreshed when the application returns from the background to the foreground
4. **Dialog**: The permission description dialog box will be automatically displayed when needed.
5. **Settings jump**: For permanently denied permissions, an option to jump to settings will be provided.
6. **Status synchronization**: After the user modifies permissions in settings, the status will be updated immediately when returning to the app.

## best practices

1. **Request on demand**: Request permissions only when you need to use the feature
2. **Clear Description**: Clearly state the purpose of the permission in `usage`
3. **Category Management**: Properly set the `required` flag to distinguish required and optional permissions
4. **Downgrade experience**: Provide downgrade experience for cases where permission is denied
5. **Persistent state**: Permission status persists across configuration changes
