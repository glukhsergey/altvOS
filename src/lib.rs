#[cfg(any(target_os = "android", test))]
mod grid;

#[cfg(any(target_os = "android", test))]
mod folders;

#[cfg(target_os = "android")]
mod android;

#[cfg(test)]
mod corners;

#[cfg(any(target_os = "android", test))]
mod window;

#[cfg(test)]
mod visibility;

#[cfg(any(target_os = "android", test))]
mod transition;

#[cfg(any(target_os = "android", test))]
mod switcher;
