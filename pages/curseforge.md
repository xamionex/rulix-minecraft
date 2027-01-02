# Rulix

A Fabric mod for **Minecraft 1.21 to 26.4.1**, including all releases in between.  
It's written by AI.  
You make your own rules for a world by connecting nodes, right in the game.  
For example: when a player kills a zombie, wait 2 seconds, then spawn two more.

![A rule that sometimes drops something nice when you break stone](https://raw.githubusercontent.com/xamionex/rulix-minecraft/refs/heads/main/screenshots/editor.png)

## Making rules

Press **J** or click Rules in the pause menu.  
New starts an empty rule, and Examples has 30 that are ready to use, like Double jump, Blood moon, Second chance or Speed on spawn.

![The list of examples](https://raw.githubusercontent.com/xamionex/rulix-minecraft/refs/heads/main/screenshots/examples.png)

- A rule begins at a **starter**, like On Kill, On Respawn, On Key Press or Every ... Seconds.
- Right-click an empty place to add a node, or drag a line from a circle and let go there.
- White lines say what happens next, and green ones carry a value.  
  Right-click a line to remove it.
- Click a field to change it.  
  Most have a list to choose from, and you can also calculate, like `amount * 2`.  
  **Insert Formula**, or a right-click in the text, lists all functions.  
  It asks for their values, and what you leave empty goes in as a name to replace later.
- **Formulas** opens a list on the right with everything you can write in a field.  
  Click something there to put it in the open field, or to add it as a node.
  ![Inserting a formula](https://raw.githubusercontent.com/xamionex/rulix-minecraft/refs/heads/main/screenshots/formulas.png)
- Hold the mouse over the title of a node to see what it does.
- Drag with the right mouse button to look around, and zoom with the wheel.
- **Test** runs the rule right away, and its nodes light up.  
  Mistakes turn the node red, and the Log has more about them.
- Ctrl+Z, Ctrl+Y, Ctrl+C, Ctrl+V, Ctrl+D and Delete work like everywhere else.

The first time you open the rules, you can go through a short tutorial.

If you play alone, the game is paused while the rules are open.  
The button in the bottom right corner changes that.

## What rules can do

There are 33 starters and 99 functions, and also variables, loops, conditions and your own functions.  
Rules can spawn mobs, give items and effects, move and hurt anyone, change blocks, the weather and the time, and show titles and particles.  
Before Damage, Before Death, Before Block Break and Before Block Use can also stop or change what's about to happen.

![Regeneration for everyone who joins or respawns](https://raw.githubusercontent.com/xamionex/rulix-minecraft/refs/heads/main/screenshots/effects.png)

Give Effect counts its strength from 0 like commands do, so 0 is Speed I and 1 is Speed II.  
It takes any strength, also far above the 255 where the game stops.  
With -1 seconds, the effect lasts until they die.

Players can also share their inventory or their hunger, or be held together by a chain.

A rule that does too much at once, like an endless loop without a Wait, is stopped before the game hangs.

## Playing together

The host decides about the rules, and they run on the host's game or the server.  
In the options, the host can let others help with **Others Can Change**:

- **Nothing** (default): others can only look at the rules.
- **Only Their Own Rules**: they can add rules, and change or delete the ones they made.
- **All Rules**: they can change everything.

Rules that run commands are always only for the host and operators.

## Sharing

More > Copy Code puts a rule in your clipboard as text, and Paste adds rules from such a text.

If you're the host, Import brings over the rules of another world.  
The rules that are already here stay as they are.  
On a server, copy the `rulix` folder of the other world into the folder of the server's world first, and call it `rulix_import`.

## Options

![The options](https://raw.githubusercontent.com/xamionex/rulix-minecraft/refs/heads/main/screenshots/options.png)

You can open them next to the list of rules, or in [Mod Menu](https://www.curseforge.com/minecraft/mc-mods/modmenu).

**Style** and **Theme** are only for you: Minecraft, Modern, Sleek, Glass, Retro, Neon and High Contrast.  
Minecraft follows your resource packs, and all others have a dark and a light theme.

**Rules** turns all rules of the world on or off, and **Others Can Change** is explained above.  
Only the host and operators can change these two, here or with `/rulix option`.

![The Modern style](https://raw.githubusercontent.com/xamionex/rulix-minecraft/refs/heads/main/screenshots/modern.png)

## How to install

1. Install [Fabric](https://fabricmc.net/use/) for your version of Minecraft.  
   It can be any release from **1.21 to 26.4.1**.
2. Put these two jars in your `.minecraft/mods` folder:
   - **`rulix-minecraft-*+*.jar`** from the [latest release](https://www.curseforge.com/minecraft/mc-mods/rulix/files).  
     There are several, so take the one for your version of Minecraft.
   - [Fabric API](https://www.curseforge.com/minecraft/mc-mods/fabric-api/files) for your version of Minecraft
3. Start Minecraft with the **Fabric** profile.  
   You can choose a style once on the title screen.  
   To turn that off, along with the tutorial, start the game with the program argument `--skip-onboarding`.

To play together, only the server or host needs the mod.  
Players without it can join and the rules work for them too, but they can't open the rules, and On Key Press doesn't know about their keys.

Rules are saved in the folder `rulix` of the world.
