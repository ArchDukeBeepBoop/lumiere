/// Where the server keeps its pictures, chosen in Settings and handed to it as `-cache`:
/// gigabytes, where the library itself is megabytes. The server moves what it has
/// to the new folder by itself, and uses its own folder for a run when the chosen
/// one's drive is unplugged.
enum PictureFolder {
    static let key = "cachePath"
}
