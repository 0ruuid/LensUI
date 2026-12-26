-- Assemble original, non-text artwork into one editable layer per sprite.
local dir = app.params.dir
local manifest = json.decode(io.open(dir.."/sprites.json","r"):read("*a"))
local sheet = Sprite(manifest.w,manifest.h,ColorMode.RGB)
for i,part in ipairs(manifest.parts) do
  local layer
  if i==1 then layer=sheet.layers[1]; sheet:deleteCel(layer:cel(1))
  else layer=sheet:newLayer() end
  layer.name=part.name
  local im=Image{fromFile=dir.."/"..part.name..".png"}
  sheet:newCel(layer,1,im,Point(part.x,part.y))
end
sheet:saveAs(dir.."/art.aseprite")
sheet:saveCopyAs(dir.."/art.png")
