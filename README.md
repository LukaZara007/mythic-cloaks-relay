# Mythic Cloaks relay

Shares capes and poses between players of the Minecraft mod Mythic Cloaks on servers that do not have the mod.

- Accounts are confirmed by Mojang, the way a Minecraft server does it. Access tokens never reach the relay.
- Two players are shown to each other only while both report seeing the other. The relay is never told which server they are on.
- Everything is kept in memory until a player disconnects. Nothing is written to disk, and names, ids and addresses are not logged.

## Put it online for free

[Create it on Render](https://render.com/deploy?repo=https://github.com/LukaZara007/mythic-cloaks-relay). Sign in, press the button and wait
until it says *Live*. Players then use the address shown there, starting with `wss://` instead of `https://`. The free
service sleeps after 15 quiet minutes and needs about a minute to wake up.

Anywhere else, build and run it with the Dockerfile and set `PUBLIC_HOST` to the host name players connect to, for example
`cloaks.example.com`.
