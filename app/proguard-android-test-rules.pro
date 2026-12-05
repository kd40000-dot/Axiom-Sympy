# Test-only annotation reference: Error Prone's IncompatibleModifiers metadata
# refers to a javac enum which is not an Android runtime API. Neither the CAS
# nor the instrumentation tests consume this annotation at runtime.
-dontwarn javax.lang.model.element.Modifier
