
# The view model is created by reflection from its (Application) constructor. The androidx
# libraries already ask for this; stated here too because a miss would only show as a crash at
# launch of the optimised build.
-keepclassmembers class app.lucent.launcher.home.HomeViewModel {
    <init>(android.app.Application);
}
