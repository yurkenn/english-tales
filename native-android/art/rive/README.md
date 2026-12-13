# Animated mascot (Rive pilot)

`tali/scene.rml` is the source of `app/src/main/res/raw/tali.riv`. It was redrawn as vector parts from
`mascot_welcome.webp`, so the eyes, mouth, arms and ribbon move separately.

The app fires one of three view model triggers by name: `happy`, `sad`, `wave`. Each plays once and returns to idle.

    rive tali                                   # preview window, no login
    rive tali --verify                          # check after every edit, no login
    rive tali --publish                         # writes tali/build/tali.riv; needs `rive login`
    cp tali/build/tali.riv ../../app/src/main/res/raw/tali.riv

On Rive's free plan the published file carries Rive's splash screen; a paid plan is needed to ship without it.
