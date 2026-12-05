# ChunkLock

**An advanced chunk-progression gamemode plugin for Minecraft servers.**

ChunkLock introduces a chunk-based progression experience, designed to bring a different style of gameplay to your Minecraft server.

Built for performance, flexibility, and compatibility with popular Minecraft server platforms.

[![Download from BuiltByBit](https://img.shields.io/badge/BuiltByBit-Download-orange?style=for-the-badge)](https://builtbybit.com/resources/any-chunklock.143577)
[![Download from Modrinth](https://img.shields.io/badge/Modrinth-Download-00AF5C?style=for-the-badge&logo=modrinth)](https://modrinth.com/plugin/any-chunklock)

## Compatibility

- **Minecraft:** 1.19.4 – 26.3+
- **Java:** 17+
- **Server software:** Paper, Purpur, Spigot and Folia
- **Build system:** Maven

## Features

- Chunk-progression gamemode
- Database support with SQLite and MySQL
- Connection pooling with HikariCP
- Configurable plugin settings
- Modern text formatting with Adventure and MiniMessage
- PlaceholderAPI integration support
- Vault integration support
- bStats metrics integration

## Requirements

- A Minecraft server running a supported server platform.
- Java 17 or newer.
- Vault and PlaceholderAPI if you want to use their integrations.

## Installation

1. Download the latest ChunkLock `.jar` from the Releases section.
2. Stop your Minecraft server.
3. Place `ChunkLock.jar` inside your server's `plugins` folder.
4. Start your server.
5. Configure the plugin files generated in the plugins directory.

## Building from Source

Make sure you have Java 17+ and Maven installed.

Clone the repository:

```bash
git clone https://github.com/anybooot/chunklock.git
```

Navigate to the project directory:

```bash
cd chunklock
```

Build the plugin:

```bash
mvn clean package
```

The compiled JAR will be generated inside:

```text
target/
```

Copy the generated JAR into your Minecraft server's `plugins` folder.

## Dependencies (for compile)

ChunkLock uses:

- [Paper API](https://papermc.io/)
- [HikariCP](https://github.com/brettwooldridge/HikariCP)
- [SQLite JDBC](https://github.com/xerial/sqlite-jdbc)
- [MySQL Connector/J](https://dev.mysql.com/downloads/connector/j/)
- [Adventure API](https://github.com/KyoriPowered/adventure)
- [PlaceholderAPI](https://github.com/PlaceholderAPI/PlaceholderAPI)
- [Vault](https://github.com/MilkBowl/Vault)

## Support

Found a bug or have a suggestion?

- [Open an Issue](https://github.com/anybooot/chunklock/issues)
- [View Source Code](https://github.com/anybooot/chunklock)

## License

Please check the repository for licensing information.

---

**Developed by [anybooot](https://github.com/anybooot)**

[GitHub Repository](https://github.com/anybooot/chunklock)
